import type { Route } from 'next'
import { STATES, readablePhone } from '@/lib/address'
import type { components } from '@/lib/api/schema'
import { countryName } from '@/lib/country'
import { dayInWords } from '@/lib/coupons'
import { daysOf, type State } from '@/lib/delivery'
import { formatPaise } from '@/lib/format'
import type { OrderStatus } from '@/lib/orders'
import { ICONS, type CategoryIcon } from '@/lib/category-icons'
import { REASONS, type Reason } from '@/lib/review-words'
import { CAUSES, inUnits, type Cause } from '@/lib/stock'
import { STATUSES as REVIEW_STATUSES, type ReviewStatus } from '../reviews/words'
import { ROLES, STATUSES, type Account } from '../users/words'

export type Entry = components['schemas']['AuditAdminEntry']
export type Action = Entry['action']
export type Difference = components['schemas']['AuditAdminDifference']
type Field = Difference['field']

/** Where in the shop an action happened, for the groups of the list to choose from. */
export const GROUPS = [
  'Accounts',
  'Catalog',
  'Stock',
  'Delivery',
  'Shipping',
  'Orders',
  'Coupons',
  'Invoices',
  'Reviews',
] as const
type Group = (typeof GROUPS)[number]

/**
 * Every action, in the words of the shop. A new one in the API fails the type check until it has words
 * here, so no entry ever shows a name such as SKU_CHANGED.
 */
export const ACTIONS: Record<Action, { text: string; group: Group }> = {
  USER_PASSWORD_CHANGED: { text: 'Password changed', group: 'Accounts' },
  USER_PASSWORD_RESET: { text: 'Password chosen with a link by email', group: 'Accounts' },
  USER_LINKED_TO_GOOGLE: { text: 'Linked to Google', group: 'Accounts' },
  USER_DEVICES_SIGNED_OUT: { text: 'Signed out on other devices', group: 'Accounts' },
  USER_AUTHENTICATOR_SET_UP: { text: 'Authenticator app set up', group: 'Accounts' },
  USER_AUTHENTICATOR_REMOVED: { text: 'Authenticator app removed', group: 'Accounts' },
  USER_CODES_BLOCKED: { text: 'Stopped after too many wrong codes', group: 'Accounts' },
  USER_MADE_ADMIN: { text: 'Made an admin', group: 'Accounts' },
  USER_SIGN_IN_BLOCKED: { text: 'Stopped after too many wrong passwords', group: 'Accounts' },
  USER_DISABLED: { text: 'Account disabled', group: 'Accounts' },
  USER_ENABLED: { text: 'Account enabled again', group: 'Accounts' },
  USER_ADMIN_REMOVED: { text: 'No longer an admin', group: 'Accounts' },
  USER_MARKETING_EMAILS_ALLOWED: { text: 'Asked for offers and news by email', group: 'Accounts' },
  USER_MARKETING_EMAILS_STOPPED: { text: 'Stopped offers and news by email', group: 'Accounts' },
  USER_DELETED: { text: 'Deleted their account', group: 'Accounts' },
  USER_DATA_EXPORTED: { text: 'Downloaded a copy of their data', group: 'Accounts' },
  CATEGORY_ADDED: { text: 'Category added', group: 'Catalog' },
  CATEGORY_CHANGED: { text: 'Category changed', group: 'Catalog' },
  CATEGORY_DELETED: { text: 'Category deleted', group: 'Catalog' },
  SPEC_FIELD_ADDED: { text: 'Specification added to a category', group: 'Catalog' },
  SPEC_FIELD_CHANGED: { text: 'Specification of a category changed', group: 'Catalog' },
  SPEC_FIELD_DELETED: { text: 'Specification of a category deleted', group: 'Catalog' },
  BRAND_ADDED: { text: 'Brand added', group: 'Catalog' },
  BRAND_RENAMED: { text: 'Brand renamed', group: 'Catalog' },
  BRAND_DELETED: { text: 'Brand deleted', group: 'Catalog' },
  PICTURE_UPLOADED: { text: 'Picture uploaded', group: 'Catalog' },
  PRODUCT_ADDED: { text: 'Product added', group: 'Catalog' },
  PRODUCT_CHANGED: { text: 'Product changed', group: 'Catalog' },
  PRODUCT_PUBLISHED: { text: 'Product put on sale', group: 'Catalog' },
  PRODUCT_ARCHIVED: { text: 'Product taken off sale', group: 'Catalog' },
  PRODUCT_DELETED: { text: 'Product deleted', group: 'Catalog' },
  SKU_ADDED: { text: 'Version of a product added', group: 'Catalog' },
  SKU_CHANGED: { text: 'Version of a product changed', group: 'Catalog' },
  SKU_DELETED: { text: 'Version of a product deleted', group: 'Catalog' },
  NEWS_BAR_CHANGED: { text: 'News bar changed', group: 'Catalog' },
  STOCK_RECEIVED: { text: 'Stock received', group: 'Stock' },
  STOCK_ADJUSTED: { text: 'Stock adjusted', group: 'Stock' },
  LOW_STOCK_LIMIT_CHANGED: { text: 'Low stock limit changed', group: 'Stock' },
  DELIVERY_ZONE_CHANGED: { text: 'Delivery to a state changed', group: 'Delivery' },
  DELIVERY_AREA_ADDED: { text: 'Delivery area added', group: 'Delivery' },
  DELIVERY_AREA_CHANGED: { text: 'Delivery area changed', group: 'Delivery' },
  DELIVERY_AREA_REMOVED: { text: 'Delivery area removed', group: 'Delivery' },
  DELIVERY_AREAS_REORDERED: { text: 'Order of the delivery areas changed', group: 'Delivery' },
  PINCODES_IMPORTED: { text: 'Pincodes imported', group: 'Delivery' },
  DELIVERY_FEE_CHANGED: { text: 'Delivery fee changed', group: 'Delivery' },
  CASH_ON_DELIVERY_RULE_CHANGED: { text: 'Cash on Delivery rule changed', group: 'Delivery' },
  COURIER_ADDED: { text: 'Courier added', group: 'Shipping' },
  COURIER_CHANGED: { text: 'Courier changed', group: 'Shipping' },
  COURIER_HIDDEN: { text: 'Courier hidden from new parcels', group: 'Shipping' },
  COURIER_OFFERED: { text: 'Courier offered for new parcels again', group: 'Shipping' },
  ORDER_STATUS_CHANGED: { text: 'Order moved to another status', group: 'Orders' },
  ORDER_CASH_COLLECTED: { text: 'Cash of an order recorded', group: 'Orders' },
  ORDER_CASH_PAID_BACK: { text: 'Cash of a returned order paid back', group: 'Orders' },
  ORDER_TRACKING_CORRECTED: { text: 'Tracking number of an order corrected', group: 'Orders' },
  COUPON_ADDED: { text: 'Coupon added', group: 'Coupons' },
  COUPON_CHANGED: { text: 'Coupon changed', group: 'Coupons' },
  COUPON_PAUSED: { text: 'Coupon paused', group: 'Coupons' },
  COUPON_RESUMED: { text: 'Coupon running again', group: 'Coupons' },
  TAX_SETTINGS_CHANGED: { text: 'Tax settings changed', group: 'Invoices' },
  TAX_SIGNATURE_CHANGED: { text: 'Signature on invoices changed', group: 'Invoices' },
  SELLER_CONTACT_CHANGED: { text: 'Customer care changed', group: 'Invoices' },
  GSTR1_EXPORTED: { text: 'Numbers for the accountant downloaded', group: 'Invoices' },
  REVIEW_PUBLISHED: { text: 'Review published', group: 'Reviews' },
  REVIEW_REJECTED: { text: 'Review not published', group: 'Reviews' },
  REVIEW_TAKEN_DOWN: { text: 'Review taken down', group: 'Reviews' },
}

export const isAction = (text: string): text is Action => Object.hasOwn(ACTIONS, text)

/** A value that is the id of something with a page of its own. */
interface Link {
  /** Such as "category", in "the old category". */
  noun: string
  page: (id: string) => Route
}

interface FieldWords {
  label: string
  /** The value in words. Without it, the value is shown as it was written. */
  text?: (value: string) => string
  link?: Link
  /** What an empty value means. Without it, "nothing". */
  none?: string
  /** A value that has no before, such as the cause of an adjustment: it is shown alone. */
  alone?: true
}

const yesOrNo = (value: string): string =>
  value === 'true' ? 'Yes' : value === 'false' ? 'No' : value

/** Java writes a list as "[Black, 128 GB]". */
const list = (value: string): string => value.replace(/^\[(.*)\]$/, '$1') || 'none'

/** A whole number in the way people in India write it, or the value as it was written. */
function counted(value: string, inWords: (count: number) => string): string {
  return /^-?[0-9]+$/.test(value) ? inWords(Number(value)) : value
}

const number = (count: number): string => count.toLocaleString('en-IN')

const stateName = (code: string): string =>
  Object.hasOwn(STATES, code) ? STATES[code as State] : code

/**
 * What a delivery area covers as inventory writes it, such as "states GOA; districts UTTAR_PRADESH Lucknow;
 * 3 pincodes: 226001, 226002, 226003", with the names of the states.
 */
function covers(value: string): string {
  return value
    .split('; ')
    .map((part) => {
      if (part.startsWith('states ')) {
        return `states ${part.slice('states '.length).split(', ').map(stateName).join(', ')}`
      }
      if (part.startsWith('districts ')) {
        const districts = part.slice('districts '.length).split(', ')
        return `districts ${districts
          .map((district) => {
            const [state = '', ...name] = district.split(' ')
            return `${name.join(' ')} in ${stateName(state)}`
          })
          .join(', ')}`
      }
      return part
    })
    .join('; ')
}

/** The pictures of a product as catalog writes them, each "<id> <description>", without the ids. */
const PICTURE_ID = /(^|; )[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12} /g
const pictures = (value: string): string => value.replace(PICTURE_ID, '$1')

/**
 * Where the goods of an order are, in the words of the shop. TypeScript refuses a status without its words, so a
 * status that a later ticket adds never shows as a code (#403).
 */
export const ORDER_STATUSES: Readonly<Record<string, string>> = {
  PENDING_PAYMENT: 'Waiting for payment',
  CONFIRMED: 'Confirmed',
  PACKED: 'Packed',
  SHIPPED: 'Shipped',
  DELIVERED: 'Delivered',
  RTO: 'Brought back by the courier',
  RETURN_REQUESTED: 'Return asked for',
  RETURNED: 'Returned',
  REPLACEMENT_DUE: 'Replacement due',
  REPLACEMENT_SHIPPED: 'Replacement shipped',
  REPLACED: 'Replaced',
  CANCELLED: 'Cancelled',
} satisfies Record<OrderStatus, string>

/** Where the money of an order is, in the words of the shop: here only the cash of an order in cash (#150). */
const ORDER_PAYMENTS: Record<string, string> = {
  COD_PENDING: 'To come from the courier',
  COD_COLLECTED: 'Paid to the shop by the courier',
  // #402: the cash of a returned order, owed and then paid back by hand.
  REFUND_PENDING: 'Owed back to the shopper',
  REFUNDED: 'Paid back to the shopper',
}

const CATEGORY: Link = { noun: 'category', page: (id) => `/admin/categories/${id}` as Route }
const BRAND: Link = { noun: 'brand', page: (id) => `/admin/brands/${id}` as Route }

/**
 * Every value that an entry can hold, in the words of the shop. A new one in the API fails the type check
 * until it has words here.
 */
export const FIELDS: Record<Field, FieldWords> = {
  USER_ROLE: { label: 'Kind of account', text: (role) => ROLES[role as Account['role']] ?? role },
  USER_STATUS: {
    label: 'State',
    text: (status) => STATUSES[status as Account['status']] ?? status,
  },
  CATEGORY_NAME: { label: 'Name' },
  CATEGORY_PARENT: { label: 'Stands in', link: CATEGORY, none: 'the top of the list' },
  CATEGORY_ICON: {
    label: 'Icon',
    text: (name) => ICONS[name as CategoryIcon]?.words ?? name,
    none: 'none',
  },
  // Its id begins with the moment of the upload, so its end tells two apart.
  CATEGORY_PICTURE: { label: 'Picture', text: (id) => `the picture ${id.slice(-8)}`, none: 'none' },
  HSN_CODE: { label: 'HSN code', none: 'that of the category' },
  GST_RATE: {
    label: 'GST rate',
    text: (bps) => counted(bps, (hundredths) => `${hundredths / 100}%`),
    none: 'that of the category',
  },
  SPEC_LABEL: { label: 'Name' },
  SPEC_GROUP: { label: 'Heading' },
  SPEC_UNIT: { label: 'Unit', none: 'none' },
  SPEC_CHOICES: { label: 'The list', text: list, none: 'none' },
  SPEC_FILTERABLE: { label: 'Filter products by it', text: yesOrNo },
  SPEC_COMPARABLE: { label: 'Compare products by it', text: yesOrNo },
  SPEC_VARIANT: { label: 'Choose a version by it', text: yesOrNo },
  BRAND_NAME: { label: 'Name' },
  PRODUCT_NAME: { label: 'Name' },
  PRODUCT_CATEGORY: { label: 'Category', link: CATEGORY },
  PRODUCT_BRAND: { label: 'Brand', link: BRAND },
  MODEL_NUMBER: { label: 'Model number', none: 'none' },
  DESCRIPTION: { label: 'Description', none: 'none' },
  WARRANTY_MONTHS: {
    label: 'Warranty',
    text: (months) => counted(months, (count) => (count === 1 ? '1 month' : `${count} months`)),
    none: 'none',
  },
  COUNTRY_OF_ORIGIN: { label: 'Country of origin', text: countryName, none: 'none' },
  MAKER: { label: 'Maker', none: 'none' },
  PIECES: { label: 'Pieces in the box', text: (pieces) => counted(pieces, number) },
  PICTURES: { label: 'Pictures', text: pictures, none: 'none' },
  SPEC_VALUES: { label: 'Specifications', none: 'none' },
  SKU_CODE: { label: 'Code' },
  MRP_PAISE: { label: 'MRP', text: (paise) => counted(paise, formatPaise) },
  PRICE_PAISE: { label: 'Price', text: (paise) => counted(paise, formatPaise) },
  WEIGHT_GRAMS: {
    label: 'Weight',
    text: (grams) => counted(grams, (count) => `${number(count)} g`),
  },
  SKU_ACTIVE: { label: 'On sale', text: yesOrNo },
  SKU_OPTIONS: { label: 'What sets it apart', text: list, none: 'none' },
  NEWS_BAR_SENTENCE: { label: 'Sentence', none: 'no bar' },
  STOCK_ON_HAND: { label: 'Units in the shop', text: (units) => counted(units, number) },
  STOCK_CAUSE: { label: 'Cause', text: (cause) => CAUSES[cause as Cause] ?? cause, alone: true },
  LOW_STOCK_LIMIT: {
    label: 'Runs low at',
    text: (units) => counted(units, inUnits),
  },
  DELIVERY_RULE: {
    label: 'What shoppers read',
    text: (rule) =>
      ({ IN_DAYS: 'How many days', NOT_DELIVERED: 'Not delivered', NOT_DECIDED: 'Not decided' })[
        rule
      ] ?? rule,
  },
  DELIVERY_DAYS: {
    label: 'Days',
    text: (days) => {
      const [fewest, most] = days.split(' to ').map(Number)
      return fewest !== undefined && most !== undefined && fewest <= most
        ? daysOf(fewest, most)
        : days
    },
    none: 'none',
  },
  CASH_ON_DELIVERY: {
    label: 'Cash on delivery',
    text: (value) => (value === 'yes' ? 'Yes' : value),
    none: 'No',
  },
  AREA_NAME: { label: 'Name' },
  AREA_COVERS: { label: 'Covers', text: covers },
  AREA_ORDER: {
    label: 'Place in the list',
    text: (order) =>
      (({ FIRST: 'At the top', LAST: 'At the bottom' }) as Record<string, string>)[order] ?? order,
  },
  PINCODES: { label: 'Pincodes that the shop knows', text: (count) => counted(count, number) },
  PINCODES_CHANGED: {
    label: 'Pincodes that moved to another district or state',
    text: (count) => counted(count, number),
    alone: true,
  },
  DELIVERY_FEE_PAISE: { label: 'Delivery fee', text: (paise) => counted(paise, formatPaise) },
  FREE_DELIVERY_FROM_PAISE: {
    label: 'Free delivery from',
    text: (paise) => counted(paise, formatPaise),
    none: 'none',
  },
  CASH_MOST_TOTAL_PAISE: {
    label: 'Highest total in cash',
    text: (paise) => counted(paise, formatPaise),
  },
  CASH_OPEN_ORDERS_MOST: {
    label: 'Orders in cash at once',
    text: (count) => counted(count, number),
  },
  CASH_FEE_PAISE: { label: 'Fee for paying in cash', text: (paise) => counted(paise, formatPaise) },
  COURIER_NAME: { label: 'Name' },
  TRACKING_PAGE: { label: 'Tracking page', none: 'none' },
  COURIER_STATUS: {
    label: 'State',
    text: (status) =>
      (({ OFFERED: 'Offered for new parcels', HIDDEN: 'Hidden' }) as Record<string, string>)[
        status
      ] ?? status,
  },
  ORDER_STATUS: { label: 'Status', text: (status) => ORDER_STATUSES[status] ?? status },
  ORDER_PAYMENT_STATUS: { label: 'Cash', text: (payment) => ORDER_PAYMENTS[payment] ?? payment },
  TRACKING_NUMBER: { label: 'Tracking number' },
  // The day of a delivery has no before: it is given once, with the move (#455).
  ORDER_DELIVERED_ON: { label: 'Delivered on', text: dayInWords, alone: true },
  COUPON_CODE: { label: 'Code' },
  COUPON_KIND: {
    label: 'Kind',
    text: (kind) =>
      (
        ({ PERCENT: 'A share of the goods', FIXED: 'An amount off the goods' }) as Record<
          string,
          string
        >
      )[kind] ?? kind,
  },
  COUPON_PERCENT: { label: 'Share', text: (percent) => `${percent}%`, none: 'none' },
  COUPON_AMOUNT_PAISE: {
    label: 'Amount off',
    text: (paise) => counted(paise, formatPaise),
    none: 'none',
  },
  COUPON_MINIMUM_ORDER_PAISE: {
    label: 'Smallest order',
    text: (paise) => counted(paise, formatPaise),
    none: 'none',
  },
  COUPON_MAXIMUM_DISCOUNT_PAISE: {
    label: 'Most off one order',
    text: (paise) => counted(paise, formatPaise),
    none: 'no limit',
  },
  COUPON_STARTS_ON: { label: 'First day', text: dayInWords },
  COUPON_ENDS_ON: { label: 'Last day', text: dayInWords, none: 'no end' },
  COUPON_TOTAL_LIMIT: {
    label: 'Orders that may use it',
    text: (count) => counted(count, number),
    none: 'no limit',
  },
  COUPON_PER_SHOPPER_LIMIT: {
    label: 'Orders of one shopper that may use it',
    text: (count) => counted(count, number),
  },
  COUPON_STATUS: {
    label: 'State',
    text: (status) =>
      (({ ACTIVE: 'Running', PAUSED: 'Paused' }) as Record<string, string>)[status] ?? status,
  },
  LEGAL_NAME: { label: 'Legal name' },
  GSTIN: { label: 'GSTIN' },
  REGISTERED_ADDRESS: { label: 'Registered address' },
  SHOP_STATE: { label: 'State where the shop is registered', text: stateName },
  INVOICE_PREFIX: { label: 'Invoice prefix' },
  // The log keeps a fingerprint of the picture and never the picture. Its beginning tells two apart.
  SIGNATURE_SHA256: {
    label: 'Signature',
    text: (sha256) => `the picture ${sha256.slice(0, 8)}`,
    none: 'none',
  },
  SUPPORT_EMAIL: { label: 'Customer care email' },
  SUPPORT_PHONE: { label: 'Customer care mobile number', text: readablePhone },
  GRIEVANCE_OFFICER_NAME: { label: 'Grievance officer' },
  GRIEVANCE_OFFICER_DESIGNATION: { label: 'Their designation' },
  EXPORTED_PERIOD: { label: 'Month or quarter', alone: true },
  REVIEW_STATUS: {
    label: 'State',
    text: (status) =>
      Object.hasOwn(REVIEW_STATUSES, status)
        ? REVIEW_STATUSES[status as ReviewStatus].word
        : status,
  },
  REVIEW_REJECTION_REASON: {
    label: 'Why not published',
    text: (reason) => (Object.hasOwn(REASONS, reason) ? REASONS[reason as Reason].label : reason),
    none: 'none',
  },
}

/** A part of a sentence: text, or a link to the page of what a value names. */
export type Piece = string | { text: string; href: Route }

/** Something that is gone, so it has no page, and an entry shows what it was. */
const isGone = (action: Action): boolean =>
  action.endsWith('_DELETED') || action === 'DELIVERY_AREA_REMOVED'

/** The label of a value, such as "Price". */
export const labelOf = (field: Field): string => FIELDS[field].label

/**
 * What changed, such as "from ₹1,299 to ₹1,199". An entry that adds something shows what it became, and
 * one that deletes something shows what it was.
 */
export function changeInWords(action: Action, change: Difference): Piece[] {
  const { was, became } = oldAndNew(action, change)
  return was === undefined ? [became] : ['from ', was, ' to ', became]
}

/**
 * The same as {@link changeInWords}, in two parts, for a page that draws an arrow between them (look B of #428):
 * what it was, and what it became. An entry that adds or deletes something has one value alone.
 */
export function oldAndNew(
  action: Action,
  { field, before, after }: Difference,
): { was?: Piece; became: Piece } {
  const words = FIELDS[field]
  if (isGone(action)) return { became: valueOf(words, before, 'the') }
  if (before === null && (action.endsWith('_ADDED') || words.alone)) {
    return { became: valueOf(words, after, 'the') }
  }
  return { was: valueOf(words, before, 'the old'), became: valueOf(words, after, 'the new') }
}

function valueOf(words: FieldWords, value: string | null | undefined, which: string): Piece {
  if (value === null || value === undefined) return words.none ?? 'nothing'
  if (words.link) return { text: `${which} ${words.link.noun}`, href: words.link.page(value) }
  return words.text ? words.text(value) : value
}

/** One value alone, such as "₹1,199", or "nothing" when there was none. */
export const pieceOf = (field: Field, value: string | null | undefined): Piece =>
  valueOf(FIELDS[field], value, 'the')

/** A value is long when it would not fit a line of a phone, such as a description. */
export const isLong = ({ before, after }: Difference): boolean =>
  (before?.length ?? 0) > 80 || (after?.length ?? 0) > 80

/**
 * Who did it. Admins have names, from their accounts. A shopper stays "A shopper": what they did to their
 * own account is found on the page of that account, and the log shows no more of them than that.
 */
export function actorOf({ actor, actorId }: Entry, names: ReadonlyMap<string, string>): string {
  switch (actor) {
    case 'ADMIN':
      return (actorId && names.get(actorId)) ?? 'An admin whose account no longer exists'
    case 'CUSTOMER':
      return 'A shopper'
    case 'STRANGER':
      return 'Somebody who was not signed in'
    case 'SHOP':
      return 'The shop itself'
    case 'OPERATOR':
      return "A command on the shop's computer"
  }
}

/**
 * What it was done to, as a link to its page, where there is one that only needs its id. Something that
 * was deleted has no page any more.
 */
export function subjectOf({ action, subject }: Entry): { text: string; href?: Route } | null {
  if (subject === null || subject === undefined) {
    if (action === 'LOW_STOCK_LIMIT_CHANGED') return { text: 'Low stock', href: '/admin/low-stock' }
    if (action === 'NEWS_BAR_CHANGED') return { text: 'News bar', href: '/admin/news-bar' }
    if (action === 'DELIVERY_AREAS_REORDERED') {
      return { text: 'Delivery areas', href: '/admin/delivery-areas' }
    }
    if (action === 'DELIVERY_FEE_CHANGED')
      return { text: 'Delivery fee', href: '/admin/delivery-fee' }
    if (action === 'CASH_ON_DELIVERY_RULE_CHANGED')
      return { text: 'Cash on Delivery', href: '/admin/cash-on-delivery' }
    if (
      action === 'TAX_SETTINGS_CHANGED' ||
      action === 'TAX_SIGNATURE_CHANGED' ||
      action === 'SELLER_CONTACT_CHANGED'
    )
      return { text: 'Tax settings', href: '/admin/tax-settings' }
    if (action === 'GSTR1_EXPORTED')
      return { text: 'Numbers for your accountant', href: '/admin/invoices/gstr-1' }
    return action === 'USER_SIGN_IN_BLOCKED'
      ? { text: 'An email address without an account' }
      : null
  }
  if (isGone(action)) return null
  if (action.startsWith('USER_')) {
    return { text: 'The account', href: `/admin/users/${subject}` as Route }
  }
  if (action.startsWith('CATEGORY_')) return { text: 'The category', href: CATEGORY.page(subject) }
  if (action.startsWith('BRAND_')) return { text: 'The brand', href: BRAND.page(subject) }
  if (action.startsWith('PRODUCT_')) {
    return { text: 'The product', href: `/admin/products/${subject}` as Route }
  }
  if (action.startsWith('DELIVERY_AREA_')) {
    return { text: 'The delivery area', href: `/admin/delivery-areas/${subject}` as Route }
  }
  if (action.startsWith('COURIER_')) {
    return { text: 'The courier', href: `/admin/couriers/${subject}` as Route }
  }
  if (action.startsWith('COUPON_')) {
    return { text: 'The coupon', href: `/admin/coupons/${subject}` as Route }
  }
  // A review that its shopper deleted since has no page any more, and the link finds none.
  if (action.startsWith('REVIEW_')) {
    return { text: 'The review', href: `/admin/reviews/${subject}` as Route }
  }
  if (
    action === 'ORDER_STATUS_CHANGED' ||
    action === 'ORDER_CASH_COLLECTED' ||
    action === 'ORDER_CASH_PAID_BACK' ||
    action === 'ORDER_TRACKING_CORRECTED'
  ) {
    return {
      text: `Order ${subject}`,
      href: `/admin/orders/${encodeURIComponent(subject)}` as Route,
    }
  }
  // The zones of the states had pages until delivery areas replaced them (#327).
  if (action === 'DELIVERY_ZONE_CHANGED' && Object.hasOwn(STATES, subject)) {
    return { text: `Delivery to ${STATES[subject as State]}` }
  }
  return null
}
