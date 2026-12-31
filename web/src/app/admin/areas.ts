import {
  Banknote,
  History,
  Landmark,
  LayoutDashboard,
  LayoutGrid,
  MapPin,
  Megaphone,
  MessageSquareText,
  Package,
  PackageMinus,
  ReceiptIndianRupee,
  ShoppingBag,
  Smartphone,
  Tag,
  TicketPercent,
  Truck,
  Users,
  type LucideIcon,
} from 'lucide-react'
import type { Route } from 'next'

export interface Area {
  href: Route
  name: string
  icon: LucideIcon
}

/**
 * Every area of admin, in the four groups of the menu that the owner picked (#423, #424). A new admin page joins one
 * group here, and its pages stand in `AdminFrame`.
 */
export const GROUPS: readonly { name: string; areas: readonly Area[] }[] = [
  {
    name: 'Every day',
    areas: [
      { href: '/admin', name: 'Start', icon: LayoutDashboard },
      { href: '/admin/orders', name: 'Orders', icon: ShoppingBag },
      { href: '/admin/invoices', name: 'Invoices', icon: ReceiptIndianRupee },
      { href: '/admin/reviews', name: 'Reviews', icon: MessageSquareText },
      { href: '/admin/low-stock', name: 'Low stock', icon: PackageMinus },
    ],
  },
  {
    name: 'What you sell',
    areas: [
      { href: '/admin/products', name: 'Products', icon: Smartphone },
      { href: '/admin/categories', name: 'Categories', icon: LayoutGrid },
      { href: '/admin/brands', name: 'Brands', icon: Tag },
    ],
  },
  {
    name: 'Delivery and payment',
    areas: [
      { href: '/admin/delivery-areas', name: 'Delivery areas', icon: MapPin },
      { href: '/admin/delivery-fee', name: 'Delivery fee', icon: Truck },
      { href: '/admin/cash-on-delivery', name: 'Cash on Delivery', icon: Banknote },
      { href: '/admin/couriers', name: 'Couriers', icon: Package },
      { href: '/admin/coupons', name: 'Coupons', icon: TicketPercent },
    ],
  },
  {
    name: 'The shop',
    areas: [
      // Newer than the drawing of #423 (#438).
      { href: '/admin/news-bar', name: 'News bar', icon: Megaphone },
      { href: '/admin/tax-settings', name: 'Tax settings', icon: Landmark },
      { href: '/admin/users', name: 'Accounts', icon: Users },
      { href: '/admin/audit', name: 'History of changes', icon: History },
    ],
  },
]

/** Every area, in the order of the menu. */
export const AREAS: readonly Area[] = GROUPS.flatMap(({ areas }) => areas)

/** The area at this address. */
export const areaOf = (href: Route): Area => AREAS.find((area) => area.href === href)!

/**
 * How an area stands to the page at this address: it is the page itself, the page is inside it, such as one order in
 * the orders, or neither. The start page holds no other page.
 */
export function placeOf(area: Pick<Area, 'href'>, address: string): 'page' | 'inside' | null {
  if (address === area.href) return 'page'
  if (area.href !== '/admin' && address.startsWith(`${area.href}/`)) return 'inside'
  return null
}
