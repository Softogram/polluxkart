import Link, { type LinkProps } from 'next/link'

/**
 * The look of a link inside a text: deep teal with a line under it, which shows that it is a link also to those
 * who see no colour (owner decision, 2026-12-29, #407). Teal itself is too faint on white.
 */
export const LINK = 'text-secondary-foreground underline underline-offset-4 hover:text-foreground'

interface Props<Address extends string> extends Omit<LinkProps<Address>, 'className'> {
  /** It stands outside of any sentence, so it is as high and as wide as a thumb needs it, also for a short name. */
  standsAlone?: boolean
}

/** A link inside a text. */
export function TextLink<Address extends string>({ standsAlone, ...props }: Props<Address>) {
  return (
    <Link<Address>
      {...props}
      className={`${LINK} ${standsAlone ? 'inline-flex min-h-11 min-w-11 items-center' : ''}`}
    />
  )
}
