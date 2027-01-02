'use client'

import { createContext, useContext, useEffect, useRef, useState, type ReactNode } from 'react'
import { Button } from '@/components/ui/Button'

const Close = createContext<(() => void) | null>(null)

/** The looks of a part, closed with what is there now, or open with its form (#428). */
const LOOKS = {
  closed: 'border border-border',
  open: 'border-2 border-primary-dark',
}

/**
 * One part of the tax settings in look B: what is there now, with "Change", which opens its form in the same box.
 * A part with nothing in it yet starts open, because there is nothing to read. Closing it gives the focus back to
 * "Change", and opening it gives the focus to the first field.
 */
export function Part({
  title,
  startsOpen,
  now,
  children,
}: {
  title: string
  startsOpen: boolean
  /** What is there now, while the part is closed. */
  now: ReactNode
  /** The form, while it is open. */
  children: ReactNode
}) {
  const [open, setOpen] = useState(startsOpen)
  const box = useRef<HTMLElement>(null)
  const change = useRef<HTMLButtonElement>(null)
  const moved = useRef(false)

  useEffect(() => {
    // Not when the page opens, only after a press.
    if (!moved.current) return
    if (open) box.current?.querySelector<HTMLElement>('input, select, textarea')?.focus()
    else change.current?.focus()
  }, [open])
  const toggle = (next: boolean) => {
    moved.current = true
    setOpen(next)
  }

  return (
    <section
      ref={box}
      aria-label={title}
      className={`min-w-0 space-y-4 rounded-xl bg-card p-5 ${LOOKS[open ? 'open' : 'closed']}`}
    >
      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <h2 className="font-heading text-lg font-semibold">{title}</h2>
        {!open && (
          <Button ref={change} kind="outline" onClick={() => toggle(true)}>
            Change <span className="sr-only">{title.toLowerCase()}</span>
          </Button>
        )}
      </div>
      {open ? (
        <Close.Provider value={startsOpen ? null : () => toggle(false)}>{children}</Close.Provider>
      ) : (
        now
      )}
    </section>
  )
}

/** "Close" beside the button that saves a part, when the part was open to change what was there. */
export function ClosePart() {
  const close = useContext(Close)
  if (!close) return null
  return (
    <Button kind="outline" onClick={close}>
      Close
    </Button>
  )
}
