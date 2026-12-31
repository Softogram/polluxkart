import Link from 'next/link'
import type { ReactNode } from 'react'
import { Logo } from '@/components/brand/Logo'
import { SHOP_NAME } from '@/lib/shop'

export const AREAS = [
  {
    href: '/admin/orders',
    name: 'Orders',
    about: 'Every order, to find the ones to pack and send, and to answer a shopper about theirs.',
  },
  { href: '/admin/products', name: 'Products', about: 'What the shop sells, with prices.' },
  {
    href: '/admin/categories',
    name: 'Categories',
    about: 'Arrange what the shop sells, and what shoppers can read about each product.',
  },
  { href: '/admin/brands', name: 'Brands', about: 'Who makes what the shop sells.' },
  {
    href: '/admin/reviews',
    name: 'Reviews',
    about: 'Reviews from shoppers, to publish each one or say why not.',
  },
  {
    href: '/admin/news-bar',
    name: 'News bar',
    about: 'One sentence above the header of every page, such as a day without deliveries.',
  },
  {
    href: '/admin/low-stock',
    name: 'Low stock',
    about: 'Versions that run out soon, so that you can order more in time.',
  },
  {
    href: '/admin/delivery-areas',
    name: 'Delivery areas',
    about:
      'Where the shop delivers, in how many days, and where shoppers may pay in cash, area by area.',
  },
  {
    href: '/admin/delivery-fee',
    name: 'Delivery fee',
    about: 'What an order pays for delivery, and from which value it is delivered free.',
  },
  {
    href: '/admin/cash-on-delivery',
    name: 'Cash on Delivery',
    about: 'How much one order may cost in cash, how many a shopper may have at once, and its fee.',
  },
  {
    href: '/admin/couriers',
    name: 'Couriers',
    about: 'Who carries the parcels, and the page where shoppers follow each one.',
  },
  {
    href: '/admin/coupons',
    name: 'Coupons',
    about: 'Codes that shoppers type at checkout for a discount, with how often each was used.',
  },
  {
    href: '/admin/invoices',
    name: 'Invoices',
    about: 'Every GST invoice that the shop issued, to find one by its number or its day.',
  },
  {
    href: '/admin/tax-settings',
    name: 'Tax settings',
    about:
      'What every GST invoice says about the shop: its legal name, GSTIN, address and signature.',
  },
  {
    href: '/admin/users',
    name: 'Accounts',
    about: 'Find the account of a shopper who needs help, and close one that is misused.',
  },
  {
    href: '/admin/audit',
    name: 'History of changes',
    about: 'Who changed what in the shop, and when. Nobody can change or delete what it says.',
  },
] as const

/**
 * Around every page for admins. It is not a layout, because that would also stand around the page
 * that says "We could not find this page" to everybody else.
 */
export function AdminFrame({ children }: { children: ReactNode }) {
  return (
    <>
      <header className="border-b border-border">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center gap-x-6 px-4 py-2">
          <Link
            href="/admin"
            aria-label={`${SHOP_NAME} admin`}
            className="inline-flex min-h-11 items-center"
          >
            <Logo size="small" />
          </Link>
          <nav aria-label="Admin">
            <ul className="flex flex-wrap gap-x-6">
              {AREAS.map(({ href, name }) => (
                <li key={href}>
                  <Link
                    href={href}
                    className="inline-flex min-h-11 items-center text-sm font-medium"
                  >
                    {name}
                  </Link>
                </li>
              ))}
            </ul>
          </nav>
        </div>
      </header>
      <main className="mx-auto max-w-5xl space-y-6 px-4 py-8">{children}</main>
    </>
  )
}
