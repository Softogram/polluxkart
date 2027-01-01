import { LoaderCircle } from 'lucide-react'
import type { ComponentProps } from 'react'

const KINDS = {
  // Dark text, because white on our teal is too faint to read (owner decision, 2026-12-23, #48).
  primary: 'bg-primary text-foreground shadow-sm hover:bg-primary/90',
  destructive: 'bg-destructive text-destructive-foreground shadow-sm hover:bg-destructive/90',
  outline: 'border border-input shadow-sm hover:bg-accent hover:text-accent-foreground',
  secondary: 'bg-secondary text-secondary-foreground shadow-sm hover:bg-secondary/80',
  ghost: 'hover:bg-accent hover:text-accent-foreground',
}
// Every size is at least 44 pixels high, so that a thumb hits it.
// `wide` fills its place, such as a card on a phone, so it has less room at the sides.
const SIZES = {
  default: 'h-11 px-4',
  large: 'h-12 px-8',
  icon: 'size-11',
  wide: 'h-11 w-full px-2',
  // The main button of a page or a form in admin: as wide as a phone, and of its own width on a laptop (#426).
  phoneWide: 'h-11 w-full px-4 lg:w-auto lg:px-6',
}

interface Look {
  kind?: keyof typeof KINDS
  size?: keyof typeof SIZES
}

/** The look of a button, for a link that should look like one. */
export function buttonStyle({ kind = 'primary', size = 'default' }: Look = {}) {
  return `inline-flex shrink-0 items-center justify-center gap-2 rounded-md text-sm font-medium whitespace-nowrap transition-colors disabled:pointer-events-none disabled:opacity-50 aria-disabled:opacity-50 [&_svg]:size-4 ${KINDS[kind]} ${SIZES[size]}`
}

interface Props extends Look, Omit<ComponentProps<'button'>, 'className'> {
  /** The press is being worked on: shows that, and takes no second one. */
  pending?: boolean
}

/** A button with only an icon in it needs an aria-label. */
export function Button({ kind, size, pending = false, disabled, children, ...props }: Props) {
  return (
    <button
      type="button"
      className={buttonStyle({ kind, size })}
      disabled={disabled || pending}
      aria-busy={pending || undefined}
      {...props}
    >
      {pending && <LoaderCircle aria-hidden className="animate-spin" />}
      {children}
    </button>
  )
}
