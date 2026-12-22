'use client'

/**
 * The heading of something that takes the place of a form. It takes the focus, so it is read out. It is a second
 * level when the page above it keeps its own heading.
 */
export function NewTitle({ level = 1, children }: { level?: 1 | 2; children: string }) {
  const Heading = level === 1 ? 'h1' : 'h2'
  return (
    <Heading ref={focus} tabIndex={-1} className="text-2xl font-bold outline-none">
      {children}
    </Heading>
  )
}

const focus = (heading: HTMLElement | null) => heading?.focus()
