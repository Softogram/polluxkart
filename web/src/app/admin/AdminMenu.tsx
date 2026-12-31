import { Menu as MenuIcon, ShoppingBag } from 'lucide-react'
import Link from 'next/link'
import type { ReactNode } from 'react'
import { Logo } from '@/components/brand/Logo'
import { SidePanel } from '@/components/store/SidePanel'
import { Badge } from '@/components/ui/Badge'
import { TextLink } from '@/components/ui/TextLink'
import { SHOP_NAME } from '@/lib/shop'
import { GROUPS } from './areas'
import { AreaLink } from './AreaLink'
import { TO_PACK } from './orders/words'

/** The panel of the menu on a phone. */
const MENU = 'admin-menu'

interface Props {
  email: string
  /**
   * The numbers that wait, each in a pill: the orders to pack in the menu and on the phone's bag, and the reviews to
   * check. Low stock has none: its number needs every version on sale, read 100 at a time (#120), which is too much
   * for every page.
   */
  counts: { orders: ReactNode; bag: ReactNode; reviews: ReactNode }
  children: ReactNode
}

/**
 * The frame of every admin page in look B (#423, #424): on a laptop the menu is a column at the left that stays in
 * sight; on a phone a bar at the top opens the same menu from the left, and leads to the orders to pack. It works
 * without JavaScript, as the shop's menu does.
 */
export function AdminMenu({ email, counts, children }: Props) {
  return (
    <div className="lg:flex">
      <header className="flex items-center gap-1 border-b border-border px-4 py-2 lg:sticky lg:top-0 lg:h-dvh lg:w-64 lg:shrink-0 lg:flex-col lg:items-stretch lg:overflow-y-auto lg:border-b-0 lg:bg-secondary lg:p-4">
        {/* The icon lines up with the edge of the page. On a laptop only the panel stays here, as a part of it. */}
        <div className="-ml-3 lg:contents">
          <SidePanel
            id={MENU}
            title="Admin menu"
            button={<MenuIcon aria-hidden />}
            label="Admin menu"
            width="menu"
            ground="secondary"
            staysOnLaptop
            titleOnPhoneOnly
          >
            <Menu email={email} counts={counts} />
          </SidePanel>
        </div>
        <div className="lg:hidden">
          <Home />
        </div>
        <div className="-mr-3 ml-auto lg:hidden">
          <Link
            href={TO_PACK}
            className="relative inline-flex size-11 items-center justify-center rounded-md hover:bg-accent"
          >
            <ShoppingBag aria-hidden className="size-5" />
            <span className="sr-only">Orders</span>
            {counts.bag}
          </Link>
        </div>
      </header>
      <div className="min-w-0 grow">{children}</div>
    </div>
  )
}

/** The logo with its label, which leads to the start page. */
function Home() {
  return (
    <Link
      href="/admin"
      aria-label={`${SHOP_NAME} admin, start`}
      className="inline-flex min-h-11 items-center gap-2"
    >
      <Logo size="small" />
      <Badge kind="outline">Admin</Badge>
    </Link>
  )
}

function Menu({ email, counts }: Pick<Props, 'email' | 'counts'>) {
  return (
    <div className="space-y-4 px-1 pb-4 lg:px-0 lg:pb-0">
      <div className="hidden px-1 lg:block">
        <Home />
      </div>
      <nav aria-label="Admin" className="space-y-4">
        {GROUPS.map(({ name, areas }) => (
          <div key={name} className="space-y-0.5">
            <h3 className="px-3 pb-1 text-sm font-semibold text-secondary-foreground">{name}</h3>
            <ul className="space-y-0.5">
              {areas.map((area) => (
                <li key={area.href}>
                  <AreaLink href={area.href}>
                    <area.icon aria-hidden className="size-5 shrink-0" />
                    <span className="grow">{area.name}</span>
                    {area.href === '/admin/orders' && counts.orders}
                    {area.href === '/admin/reviews' && counts.reviews}
                  </AreaLink>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </nav>
      <div className="space-y-1 border-t border-border px-3 pt-4">
        <p className="text-sm break-words text-secondary-foreground">{`Signed in as ${email}`}</p>
        <TextLink href="/" standsAlone>
          To the shop
        </TextLink>
      </div>
    </div>
  )
}
