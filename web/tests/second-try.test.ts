import { mkdtempSync, readdirSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, relative } from 'node:path'
import type { TestCase, TestResult } from '@playwright/test/reporter'
import { describe, expect, it } from 'vitest'
import { droppedIn, isANetworkChange, NETWORK_CHANGED, notesOf } from '../e2e/network-change'
import SecondTryReporter from '../e2e/second-try-reporter'
import tries from '../e2e/tries/playwright.config'
import config, { SECOND_TRY_REPORTER } from '../playwright.config'

const E2E = new URL('../e2e', import.meta.url).pathname

/** Each file of e2e/ by its place in it, with its text. */
const files = readdirSync(E2E, { recursive: true, encoding: 'utf8' })
  .filter((name) => name.endsWith('.ts'))
  .map((name) => ({
    name: relative(E2E, join(E2E, name)),
    text: readFileSync(join(E2E, name), 'utf8'),
  }))

/** The names that a file takes from a module, without those that are only types. */
function namesFrom(text: string, module: RegExp): string[] {
  return [...text.matchAll(/import\s*\{([^}]*)\}\s*from\s*'([^']+)'/g)]
    .filter(([, , from]) => module.test(from!))
    .flatMap(([, names]) => names!.split(','))
    .map((name) => name.trim())
    .filter((name) => name !== '' && !name.startsWith('type '))
    .map((name) => name.split(/\s+as\s+/)[0]!)
}

describe('the one second try of a browser test (#370)', () => {
  it('is allowed once, and no more', () => {
    expect(config.retries).toBe(1)
    expect(config.projects!.every((project) => project.retries === undefined)).toBe(true)
  })

  it('knows how each try ended, also in the tries of e2e/second-try.spec.ts', () => {
    expect(config.reporter).toContainEqual([SECOND_TRY_REPORTER])
    expect(tries.reporter).toContainEqual([SECOND_TRY_REPORTER])
    expect(tries.retries).toBe(config.retries)
  })

  it('goes through e2e/second-try.ts, which refuses it to every other failure', () => {
    const outside = files
      .filter(({ name }) => name !== 'second-try.ts')
      .filter(({ text }) => namesFrom(text, /^@playwright\/test$/).includes('test'))
      .map(({ name }) => name)
    expect(outside).toEqual([])
  })

  it('is in every browser test, because each takes its test from ./shop or ./second-try', () => {
    const tests = files.filter(({ name }) => /\.(spec|try)\.ts$/.test(name))
    expect(tests.length).toBeGreaterThan(40)
    const without = tests
      .filter(({ text }) => !namesFrom(text, /^\.\.?\/(shop|second-try)$/).includes('test'))
      .map(({ name }) => name)
    expect(without).toEqual([])
  })

  it('is not allowed more often by any file of the tests', () => {
    expect(files.filter(({ text }) => /\bretries\s*:/.test(text)).map(({ name }) => name)).toEqual(
      [],
    )
  })

  it('also hears of what a Chrome that a test starts itself dropped', () => {
    // The worker's browser is watched in e2e/second-try.ts. Lighthouse's is not, so its test reads it.
    const ownChrome = files.filter(({ text }) => /chromium\.(launch|connect)/.test(text))
    expect(ownChrome.map(({ name }) => name)).toContain('speed.spec.ts')
    const deaf = ownChrome
      .filter(({ text }) => !/noteNetworkChange\(|watchForNetworkChanges\(/.test(text))
      .map(({ name }) => name)
    expect(deaf).toEqual([])
  })

  it('is earned only by the words of Chrome for a change of the network', () => {
    expect(isANetworkChange(NETWORK_CHANGED)).toBe(true)
    expect(NETWORK_CHANGED).toBe('net::ERR_NETWORK_CHANGED')
    for (const other of [
      'net::ERR_CONNECTION_RESET',
      'net::ERR_CONNECTION_REFUSED',
      'net::ERR_FAILED',
      'net::ERR_ABORTED',
      'net::ERR_INTERNET_DISCONNECTED',
      'net::ERR_NETWORK_CHANGED, and then some',
      'ERR_NETWORK_CHANGED',
      '',
      undefined,
    ])
      expect(isANetworkChange(other), String(other)).toBe(false)
  })
})

describe('what Chrome dropped in a run of Lighthouse', () => {
  const sent = (requestId: string, url: string) => ({
    method: 'Network.requestWillBeSent',
    params: { requestId, request: { url } },
  })
  const failed = (requestId: string, errorText: string) => ({
    method: 'Network.loadingFailed',
    params: { requestId, errorText },
  })

  it('is each request that failed because the network changed, by its address', () => {
    const log = [
      sent('1', 'https://localhost/'),
      sent('2', 'https://localhost/api/v1/cart'),
      sent('3', 'https://localhost/api/v1/auth/session'),
      sent('4', 'https://localhost/missing.png'),
      failed('2', NETWORK_CHANGED),
      failed('3', NETWORK_CHANGED),
      failed('4', 'net::ERR_CONNECTION_RESET'),
      { method: 'Network.loadingFinished', params: { requestId: '1' } },
    ]
    expect(droppedIn(log)).toEqual([
      'https://localhost/api/v1/cart',
      'https://localhost/api/v1/auth/session',
    ])
  })

  it('is nothing when every request that failed failed for another reason', () => {
    const log = [
      sent('1', 'https://localhost/'),
      failed('1', 'net::ERR_FAILED'),
      { method: 'Network.loadingFailed', params: { requestId: '2' } },
      { method: 'Page.loadEventFired' },
      { method: 'Network.requestWillBeSent', params: { requestId: '5' } },
    ]
    expect(droppedIn(log)).toEqual([])
    expect(droppedIn([])).toEqual([])
  })

  it('names a request that it never saw sent by its number', () => {
    expect(droppedIn([failed('9', NETWORK_CHANGED)])).toEqual(['the request 9'])
  })
})

describe('the website image', () => {
  it('leaves out every test of the browser tests, as it leaves out what they test', () => {
    const WEB = new URL('..', import.meta.url).pathname
    const ignored = readFileSync(join(WEB, '.dockerignore'), 'utf8').split('\n')
    expect(ignored).toEqual(expect.arrayContaining(['e2e/', 'playwright.config.ts']))
    const readers = ['src', 'tests'].flatMap((folder) =>
      readdirSync(join(WEB, folder), { recursive: true, encoding: 'utf8' })
        .map((name) => join(folder, name))
        .filter((name) => /\.tsx?$/.test(name))
        .filter((name) =>
          /from '(\.\.\/)+(e2e\/|playwright\.config)/.test(readFileSync(join(WEB, name), 'utf8')),
        ),
    )
    expect(readers).toContain('tests/second-try.test.ts')
    expect(readers.filter((name) => !ignored.includes(name))).toEqual([])
  })
})

describe('how a try ended', () => {
  it('is written where the second try reads it', () => {
    const outputDir = mkdtempSync(join(tmpdir(), 'second-try-'))
    try {
      const reporter = new SecondTryReporter()
      const test = {
        id: 'abc-123',
        parent: { project: () => ({ outputDir }) },
      } as unknown as TestCase
      reporter.onTestEnd(test, { retry: 0, status: 'skipped' } as TestResult)
      reporter.onTestEnd(test, { retry: 1, status: 'failed' } as TestResult)
      expect(readFileSync(notesOf(outputDir, 'abc-123', 0).ended, 'utf8')).toBe('skipped')
      expect(readFileSync(notesOf(outputDir, 'abc-123', 1).ended, 'utf8')).toBe('failed')
      expect(reporter.printsToStdio()).toBe(false)
    } finally {
      rmSync(outputDir, { recursive: true, force: true })
    }
  })

  it('keeps the tries of two tests and of two tries apart', () => {
    const notes = [notesOf('/out', 'a', 0), notesOf('/out', 'a', 1), notesOf('/out', 'b', 0)]
    const files = notes.flatMap(({ dropped, ended }) => [dropped, ended])
    expect(new Set(files).size).toBe(6)
    expect(files.every((file) => file.startsWith('/out/network-changes/'))).toBe(true)
  })
})
