import Link, { type LinkProps } from 'next/link'

/** A link inside a text. The line under it shows that it is one, also to those who see no colour. */
export function TextLink<Address extends string>(props: Omit<LinkProps<Address>, 'className'>) {
  return <Link<Address> {...props} className="text-primary underline underline-offset-4" />
}
