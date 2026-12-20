import Link, { type LinkProps } from 'next/link'

interface Props<Address extends string> extends Omit<LinkProps<Address>, 'className'> {
  /** It stands outside of any sentence, so it is as high as a thumb needs it. */
  standsAlone?: boolean
}

/** A link inside a text. The line under it shows that it is one, also to those who see no colour. */
export function TextLink<Address extends string>({ standsAlone, ...props }: Props<Address>) {
  return (
    <Link<Address>
      {...props}
      className={`text-primary underline underline-offset-4 ${standsAlone ? 'inline-flex min-h-11 items-center' : ''}`}
    />
  )
}
