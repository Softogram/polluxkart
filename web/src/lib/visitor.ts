import { useSyncExternalStore } from 'react'
import { browserApi } from './api/browser'
import { ApiError, unwrap } from './api/errors'
import type { components } from './api/schema'

type Visitor = components['schemas']['SessionView']

let visitor: Visitor | null = null
const watchers = new Set<() => void>()

/**
 * Whether somebody is signed in, and their name. Only for showing it: the API decides what they may do.
 * Null as long as nobody knows. Pages for everyone are the same for everyone, so the browser asks.
 */
export function useVisitor(): Visitor | null {
  return useSyncExternalStore(
    watch,
    () => visitor,
    () => null,
  )
}

/** Call it when somebody signed in or changed their name, and the page stays. */
export async function askWhoIsHere(): Promise<void> {
  try {
    visitor = await unwrap(browserApi.GET('/api/v1/auth/session'))
  } catch (error) {
    if (!(error instanceof ApiError)) throw error
    visitor = null
  }
  watchers.forEach((tell) => tell())
}

function watch(tell: () => void) {
  watchers.add(tell)
  return () => watchers.delete(tell)
}
