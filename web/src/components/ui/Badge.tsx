import type { ReactNode } from 'react'

const KINDS = {
  // Dark text on teal, as on the buttons (#48).
  primary: 'border-transparent bg-primary text-foreground',
  secondary: 'border-transparent bg-secondary text-secondary-foreground',
  destructive: 'border-transparent bg-destructive text-destructive-foreground',
  warning: 'border-transparent bg-warning text-warning-foreground',
  // The discount on the picture of a card (#407).
  accent: 'border-transparent bg-accent text-accent-foreground',
  outline: 'text-foreground',
  // White on this green is hard to read, so the colour is a dot beside dark text.
  success: 'text-foreground before:size-2 before:rounded-full before:bg-success',
}

/** The text says what the colour means, because not everyone can tell the colours apart. */
export function Badge({
  kind = 'primary',
  children,
}: {
  kind?: keyof typeof KINDS
  children: ReactNode
}) {
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-md border px-2.5 py-0.5 text-xs font-semibold ${KINDS[kind]}`}
    >
      {children}
    </span>
  )
}
