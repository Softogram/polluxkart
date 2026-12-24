import { mkdirSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import type { Reporter, TestCase, TestResult } from '@playwright/test/reporter'
import { notesOf } from './network-change'

/**
 * Writes down how each try of each test ended, for the fixture `secondTry` of ./second-try.ts (#370). Only
 * Playwright's runner knows a try that never ran: when the `beforeAll` of a group fails, it fails the test that ran
 * it and calls the group's other tests skipped, and then tries them all again.
 */
export default class SecondTryReporter implements Reporter {
  onTestEnd(test: TestCase, result: TestResult) {
    const project = test.parent.project()
    if (!project) return
    const { ended } = notesOf(project.outputDir, test.id, result.retry)
    mkdirSync(path.dirname(ended), { recursive: true })
    writeFileSync(ended, result.status)
  }

  printsToStdio() {
    return false
  }
}
