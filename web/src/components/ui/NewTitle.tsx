'use client'

/** The heading of something that takes the place of a form. It takes the focus, so it is read out. */
export function NewTitle({ children }: { children: string }) {
  return (
    <h1 ref={focus} tabIndex={-1} className="text-2xl font-bold outline-none">
      {children}
    </h1>
  )
}

const focus = (heading: HTMLElement | null) => heading?.focus()
