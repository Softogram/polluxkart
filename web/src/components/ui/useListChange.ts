'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useTransition } from 'react'
import { explain } from '@/lib/api/explain'

/**
 * For a list whose buttons change it, such as addresses or devices. `change` does the work, says what
 * happened, and asks the server for the list again.
 */
export function useListChange() {
  const router = useRouter()
  const heading = useRef<HTMLHeadingElement>(null)
  const [news, setNews] = useState('')
  const [mistake, setMistake] = useState('')
  const [pending, startTransition] = useTransition()

  const change = (work: () => Promise<unknown>, done: string) =>
    startTransition(async () => {
      const failed = await work().then(() => '', explain)
      setMistake(failed)
      setNews(failed ? '' : done)
      // The button that was pressed may be about to go, and the keyboard must not start at the top again.
      if (!failed) heading.current?.focus()
      // Also after a mistake: the list may be older than what happened on another device.
      router.refresh()
    })

  return {
    change,
    /** For the heading of the list, which needs tabIndex={-1}. */
    heading,
    mistake,
    /** For an element with role="status". */
    news,
    pending,
  }
}
