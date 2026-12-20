'use client'

import { useRouter } from 'next/navigation'
import { useEffect, useRef, useState, useTransition, type ReactNode, type SubmitEvent } from 'react'
import { Button } from '@/components/ui/Button'
import { browserApi } from '@/lib/api/browser'
import { addressOf, chosenAt, findProducts, pageOf, type Place } from '@/lib/api/product-list'

interface Props {
  place: Place
  /** What is chosen now, as it stands in the address. */
  filters: string
  /** How many products that shows. */
  total: number
  children: ReactNode
}

/**
 * The form around the filters of a list. Nothing changes before somebody presses the button, which says how
 * many products there will be. Without JavaScript the browser sends the form by itself, to the same page.
 */
export function FilterForm({ place, filters, total, children }: Props) {
  const router = useRouter()
  const form = useRef<HTMLFormElement>(null)
  const [isOnItsWay, goOn] = useTransition()
  // What the form says, and for which choice the API has counted the products.
  const [chosen, setChosen] = useState(filters)
  const [counted, setCounted] = useState({ filters, total })

  const inForm = () => {
    const fields = new FormData(form.current!)
    return chosenAt(
      place,
      Object.fromEntries([...fields.keys()].map((name) => [name, fields.getAll(name).map(String)])),
    )
  }

  useEffect(() => {
    if (chosen === filters || !form.current!.checkValidity()) return
    let isOutdated = false
    // Who ticks three boxes asks once.
    const timer = setTimeout(() => {
      findProducts(browserApi, place, new URLSearchParams(chosen), 1).then(
        ({ list }) => {
          if (!isOutdated) setCounted({ filters: chosen, total: list.totalItems })
        },
        () => {}, // The button works without a number too.
      )
    }, 300)
    return () => {
      isOutdated = true
      clearTimeout(timer)
    }
  }, [chosen, filters, place])

  function show(event: SubmitEvent) {
    event.preventDefault()
    goOn(() => router.replace(addressOf(place, inForm())))
  }

  // The panel of a phone stays until the products are there.
  const wasOnItsWay = useRef(false)
  useEffect(() => {
    if (wasOnItsWay.current && !isOnItsWay) form.current!.closest('dialog')?.close()
    wasOnItsWay.current = isOnItsWay
  }, [isOnItsWay])

  // The form stays when the page changes, also because a filter was taken away above the products.
  const shown = useRef(filters)
  useEffect(() => {
    if (shown.current !== filters) form.current!.reset()
    shown.current = filters
  }, [filters])

  return (
    <form
      ref={form}
      action={pageOf(place)}
      aria-label="Filter and sort"
      // After a reload the browser would put back what was ticked but never shown.
      autoComplete="off"
      // Whatever has the focus stays above the button.
      className="[&_:is(input,select,summary)]:scroll-mb-24"
      onChange={() => setChosen(inForm().toString())}
      onReset={() => setChosen(filters)}
      onSubmit={show}
    >
      {'search' in place && <input type="hidden" name="q" value={place.search} />}
      {children}
      <div className="sticky bottom-0 border-t border-border bg-background py-4 *:w-full">
        <Button type="submit" pending={isOnItsWay}>
          {labelFor(chosen === filters ? total : chosen === counted.filters ? counted.total : null)}
        </Button>
      </div>
    </form>
  )
}

function labelFor(total: number | null): string {
  if (total === null) return 'Show results'
  return total === 1 ? 'Show one result' : `Show ${total} results`
}
