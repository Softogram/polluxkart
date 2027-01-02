import { describe, expect, it } from 'vitest'
import {
  ACTIONS,
  FIELDS,
  GROUPS,
  actorOf,
  changeInWords,
  isAction,
  isLong,
  oldAndNew,
  pieceOf,
  subjectOf,
  type Action,
  type Difference,
  type Entry,
} from './words'

const change = (
  field: Difference['field'],
  before: string | null,
  after: string | null,
): Difference => ({ field, before, after })

const entry = (overrides: Partial<Entry>): Entry => ({
  id: 'entry',
  happenedAt: '2026-12-21T06:30:00Z',
  actor: 'ADMIN',
  actorId: 'asha',
  action: 'PRODUCT_CHANGED',
  subject: 'phone',
  changes: [],
  requestId: null,
  ...overrides,
})

describe('the words of an action', () => {
  it('are plain words, never the name that the API uses', () => {
    for (const [action, { text, group }] of Object.entries(ACTIONS)) {
      expect(text, action).not.toMatch(/_|[A-Z]{2}/)
      expect(GROUPS).toContain(group)
    }
  })

  it('differ from one action to the next, so the list to choose from has no twins', () => {
    const texts = Object.values(ACTIONS).map(({ text }) => text)
    expect(new Set(texts).size).toBe(texts.length)
  })

  it('put the couriers into a group of their own, Shipping', () => {
    const shipping = Object.entries(ACTIONS)
      .filter(([, { group }]) => group === 'Shipping')
      .map(([action]) => action)
    expect(shipping).toEqual([
      'COURIER_ADDED',
      'COURIER_CHANGED',
      'COURIER_HIDDEN',
      'COURIER_OFFERED',
    ])
  })

  it('put the coupons into a group of their own, Coupons', () => {
    const coupons = Object.entries(ACTIONS)
      .filter(([, { group }]) => group === 'Coupons')
      .map(([action]) => action)
    expect(coupons).toEqual(['COUPON_ADDED', 'COUPON_CHANGED', 'COUPON_PAUSED', 'COUPON_RESUMED'])
  })

  it('say the days and amounts of a coupon as people in India read them', () => {
    expect(
      changeInWords('COUPON_CHANGED', {
        field: 'COUPON_ENDS_ON',
        before: null,
        after: '2026-12-31',
      }),
    ).toEqual(['from ', 'no end', ' to ', '31 December 2026'])
    expect(
      changeInWords('COUPON_ADDED', {
        field: 'COUPON_MAXIMUM_DISCOUNT_PAISE',
        before: null,
        after: '50000',
      }),
    ).toEqual(['₹500'])
    expect(
      changeInWords('COUPON_CHANGED', { field: 'COUPON_PERCENT', before: '10', after: '15' }),
    ).toEqual(['from ', '10%', ' to ', '15%'])
    expect(subjectOf({ action: 'COUPON_PAUSED', subject: 'c1' } as Entry)).toEqual({
      text: 'The coupon',
      href: '/admin/coupons/c1',
    })
  })

  // W12 of docs/design/test/issue-161-review-moderation.md.
  it('put the decisions about reviews into a group of their own, Reviews, and lead to the review', () => {
    const reviews = Object.entries(ACTIONS)
      .filter(([, { group }]) => group === 'Reviews')
      .map(([action]) => action)
    expect(reviews).toEqual(['REVIEW_PUBLISHED', 'REVIEW_REJECTED', 'REVIEW_TAKEN_DOWN'])
    for (const action of reviews as Action[]) {
      expect(subjectOf({ action, subject: 'r1' } as Entry)).toEqual({
        text: 'The review',
        href: '/admin/reviews/r1',
      })
    }
    expect(
      changeInWords('REVIEW_TAKEN_DOWN', change('REVIEW_STATUS', 'PUBLISHED', 'REJECTED')),
    ).toEqual(['from ', 'Published', ' to ', 'Not published'])
    expect(
      changeInWords(
        'REVIEW_TAKEN_DOWN',
        change('REVIEW_REJECTION_REASON', null, 'PERSONAL_DETAILS'),
      ),
    ).toEqual([
      'from ',
      'none',
      ' to ',
      'Personal details, such as a phone number, an email or an address',
    ])
    expect(
      changeInWords('REVIEW_REJECTED', change('REVIEW_REJECTION_REASON', 'ABUSIVE', 'LOUD')),
    ).toEqual(['from ', 'Abusive, hateful or obscene words', ' to ', 'LOUD'])
  })

  // W8 of docs/design/test/issue-438-news-bar.md
  it('show the sentence above the header before and after, and lead to its page', () => {
    expect(ACTIONS.NEWS_BAR_CHANGED).toEqual({ text: 'News bar changed', group: 'Catalog' })
    expect(subjectOf({ action: 'NEWS_BAR_CHANGED', subject: null } as Entry)).toEqual({
      text: 'News bar',
      href: '/admin/news-bar',
    })
    const words = (before: string | null, after: string | null) =>
      changeInWords('NEWS_BAR_CHANGED', change('NEWS_BAR_SENTENCE', before, after))
    expect(words(null, 'Closed on 26 January.')).toEqual([
      'from ',
      'no bar',
      ' to ',
      'Closed on 26 January.',
    ])
    expect(words('Closed on 26 January.', null)).toEqual([
      'from ',
      'Closed on 26 January.',
      ' to ',
      'no bar',
    ])
  })

  it('put the tax details into a group of their own, Invoices, and lead to their page', () => {
    const invoices = Object.entries(ACTIONS)
      .filter(([, { group }]) => group === 'Invoices')
      .map(([action]) => action)
    expect(invoices).toEqual([
      'TAX_SETTINGS_CHANGED',
      'TAX_SIGNATURE_CHANGED',
      'SELLER_CONTACT_CHANGED',
      'GSTR1_EXPORTED',
    ])
    for (const action of [
      'TAX_SETTINGS_CHANGED',
      'TAX_SIGNATURE_CHANGED',
      'SELLER_CONTACT_CHANGED',
    ] as const) {
      expect(subjectOf({ action, subject: null } as Entry)).toEqual({
        text: 'Tax settings',
        href: '/admin/tax-settings',
      })
    }
  })

  // W7 of docs/design/test/issue-158-gstr1-export.md
  it('say which month or quarter an admin downloaded for the accountant, and lead to that page', () => {
    expect(ACTIONS.GSTR1_EXPORTED.text).toBe('Numbers for the accountant downloaded')
    expect(subjectOf({ action: 'GSTR1_EXPORTED', subject: null } as Entry)).toEqual({
      text: 'Numbers for your accountant',
      href: '/admin/invoices/gstr-1',
    })
    expect(
      changeInWords('GSTR1_EXPORTED', change('EXPORTED_PERIOD', null, '2026-10 to 2026-12')),
    ).toEqual(['2026-10 to 2026-12'])
  })

  it('name the state of the shop, and tell two signatures apart without showing one', () => {
    expect(
      changeInWords('TAX_SETTINGS_CHANGED', change('SHOP_STATE', 'UTTAR_PRADESH', 'KARNATAKA')),
    ).toEqual(['from ', 'Uttar Pradesh', ' to ', 'Karnataka'])
    expect(
      changeInWords(
        'TAX_SIGNATURE_CHANGED',
        change('SIGNATURE_SHA256', null, 'ab12cd34'.repeat(8)),
      ),
    ).toEqual(['from ', 'none', ' to ', 'the picture ab12cd34'])
  })

  // #171: what every page shows, so the history may show it too.
  it('name how shoppers reach the shop, with the mobile number as the footer writes it', () => {
    expect(ACTIONS.SELLER_CONTACT_CHANGED.text).toBe('Customer care changed')
    expect(
      changeInWords('SELLER_CONTACT_CHANGED', change('SUPPORT_PHONE', '9876543210', '9123456780')),
    ).toEqual(['from ', '98765 43210', ' to ', '91234 56780'])
    expect(
      changeInWords('SELLER_CONTACT_CHANGED', change('SUPPORT_EMAIL', null, 'care@example.com')),
    ).toEqual(['from ', 'nothing', ' to ', 'care@example.com'])
    expect(FIELDS.GRIEVANCE_OFFICER_NAME.label).toBe('Grievance officer')
    expect(FIELDS.GRIEVANCE_OFFICER_DESIGNATION.label).toBe('Their designation')
  })

  it('put the moves of orders into a group of their own, Orders', () => {
    expect(ACTIONS.ORDER_STATUS_CHANGED).toEqual({
      text: 'Order moved to another status',
      group: 'Orders',
    })
  })

  // W12 of #150: the record of an order's cash, with the change of where its money is.
  it('put the cash of an order in Orders, and say where its money went', () => {
    expect(ACTIONS.ORDER_CASH_COLLECTED).toEqual({
      text: 'Cash of an order recorded',
      group: 'Orders',
    })
    expect(
      changeInWords(
        'ORDER_CASH_COLLECTED',
        change('ORDER_PAYMENT_STATUS', 'COD_PENDING', 'COD_COLLECTED'),
      ),
    ).toEqual(['from ', 'To come from the courier', ' to ', 'Paid to the shop by the courier'])
    expect(pieceOf('ORDER_PAYMENT_STATUS', 'CAPTURED')).toBe('CAPTURED')
  })

  // W8 of docs/design/test/issue-402-cash-paid-back.md: the cash of a returned order paid back.
  it('put the cash paid back in Orders, and say where its money went', () => {
    expect(ACTIONS.ORDER_CASH_PAID_BACK).toEqual({
      text: 'Cash of a returned order paid back',
      group: 'Orders',
    })
    expect(
      changeInWords(
        'ORDER_CASH_PAID_BACK',
        change('ORDER_PAYMENT_STATUS', 'REFUND_PENDING', 'REFUNDED'),
      ),
    ).toEqual(['from ', 'Owed back to the shopper', ' to ', 'Paid back to the shopper'])
  })

  // W6 of docs/design/test/issue-453-correct-tracking-number.md: a tracking number corrected, with both numbers.
  it('put a corrected tracking number in Orders, with the wrong number and the right one', () => {
    expect(ACTIONS.ORDER_TRACKING_CORRECTED).toEqual({
      text: 'Tracking number of an order corrected',
      group: 'Orders',
    })
    expect(FIELDS.TRACKING_NUMBER.label).toBe('Tracking number')
    expect(
      changeInWords('ORDER_TRACKING_CORRECTED', change('TRACKING_NUMBER', 'AWB 123', 'AWB 124')),
    ).toEqual(['from ', 'AWB 123', ' to ', 'AWB 124'])
  })

  // A1 of docs/design/test/issue-455-day-of-delivery.md: the day of a delivery, as the admin gave it.
  it('write the day of a delivery as people in India read it', () => {
    expect(FIELDS.ORDER_DELIVERED_ON.label).toBe('Delivered on')
    expect(
      changeInWords('ORDER_STATUS_CHANGED', change('ORDER_DELIVERED_ON', null, '2026-12-23')),
    ).toEqual(['23 December 2026'])
  })

  it('know which texts are actions', () => {
    expect(isAction('SKU_CHANGED')).toBe(true)
    expect(isAction('USER_FORGOTTEN')).toBe(false)
    expect(isAction('toString')).toBe(false)
  })
})

describe('the old and the new value apart (look B of #428)', () => {
  it('gives both for a change, and the same words as the sentence', () => {
    const price = change('PRICE_PAISE', '129900', '119900')
    expect(oldAndNew('SKU_CHANGED', price)).toEqual({ was: '₹1,299', became: '₹1,199' })
    expect(changeInWords('SKU_CHANGED', price)).toEqual(['from ', '₹1,299', ' to ', '₹1,199'])
  })

  it('gives one value alone for what was added, and for what was deleted', () => {
    expect(oldAndNew('COUPON_ADDED', change('COUPON_CODE', null, 'NEWYEAR10'))).toEqual({
      became: 'NEWYEAR10',
    })
    expect(oldAndNew('CATEGORY_DELETED', change('CATEGORY_NAME', 'Phones', null))).toEqual({
      became: 'Phones',
    })
  })
})

describe('the words of a value', () => {
  it('have a label in plain words for every field', () => {
    for (const [field, { label }] of Object.entries(FIELDS)) {
      expect(label, field).not.toMatch(/_|PAISE|BPS/)
    }
  })

  it('name every status of an order in words, and a status that they do not know as it is', () => {
    expect(
      changeInWords('ORDER_STATUS_CHANGED', change('ORDER_STATUS', 'PENDING_PAYMENT', 'CANCELLED')),
    ).toEqual(['from ', 'Waiting for payment', ' to ', 'Cancelled'])
    const statuses = [
      'PENDING_PAYMENT',
      'CONFIRMED',
      'PACKED',
      'SHIPPED',
      'DELIVERED',
      'RTO',
      'RETURN_REQUESTED',
      'RETURNED',
      'CANCELLED',
    ]
    const words = statuses.map((status) => pieceOf('ORDER_STATUS', status))
    for (const [index, said] of words.entries()) {
      expect(said, statuses[index]).not.toMatch(/_|[A-Z]{2}/)
    }
    expect(new Set(words).size).toBe(statuses.length)
    expect(pieceOf('ORDER_STATUS', 'LOST_AT_SEA')).toBe('LOST_AT_SEA')
  })

  it('name pictures by what they show, without the ids of their files', () => {
    const two =
      '01a297e4-4b21-7613-b3a5-47cf81e005a2 Ledger from the front; ' +
      '01a297e4-4b21-7613-b3a5-47cf81e005a3 Ledger from the back (Colour: Blue)'
    expect(pieceOf('PICTURES', two)).toBe(
      'Ledger from the front; Ledger from the back (Colour: Blue)',
    )
    expect(pieceOf('PICTURES', null)).toBe('none')
  })

  it('write money in rupees, as people in India write it', () => {
    expect(changeInWords('SKU_CHANGED', change('PRICE_PAISE', '12999900', '11999950'))).toEqual([
      'from ',
      '₹1,29,999',
      ' to ',
      '₹1,19,999.50',
    ])
    expect(changeInWords('SKU_CHANGED', change('MRP_PAISE', '0', '100'))).toEqual([
      'from ',
      '₹0',
      ' to ',
      '₹1',
    ])
  })

  it('write GST as a percent, from hundredths of one', () => {
    expect(changeInWords('CATEGORY_CHANGED', change('GST_RATE', '1800', '25'))).toEqual([
      'from ',
      '18%',
      ' to ',
      '0.25%',
    ])
    expect(changeInWords('PRODUCT_CHANGED', change('GST_RATE', null, '1200'))).toEqual([
      'from ',
      'that of the category',
      ' to ',
      '12%',
    ])
  })

  it('write yes and no, units and counts in words', () => {
    expect(changeInWords('SKU_CHANGED', change('SKU_ACTIVE', 'true', 'false'))).toEqual([
      'from ',
      'Yes',
      ' to ',
      'No',
    ])
    expect(pieceOf('WARRANTY_MONTHS', '1')).toBe('1 month')
    expect(pieceOf('WARRANTY_MONTHS', '24')).toBe('24 months')
    expect(pieceOf('WEIGHT_GRAMS', '1250')).toBe('1,250 g')
    expect(pieceOf('PIECES', '2')).toBe('2')
    expect(pieceOf('STOCK_ON_HAND', '100000')).toBe('1,00,000')
    expect(pieceOf('LOW_STOCK_LIMIT', '1')).toBe('1 unit')
    expect(pieceOf('LOW_STOCK_LIMIT', '3')).toBe('3 units')
    expect(pieceOf('PINCODES', '19300')).toBe('19,300')
    expect(pieceOf('DELIVERY_DAYS', '2 to 4')).toBe('2 to 4 days')
    expect(pieceOf('DELIVERY_DAYS', '1 to 1')).toBe('1 day')
    expect(pieceOf('DELIVERY_RULE', 'NOT_DELIVERED')).toBe('Not delivered')
    expect(pieceOf('DELIVERY_RULE', 'IN_DAYS')).toBe('How many days')
    expect(pieceOf('DELIVERY_FEE_PAISE', '4900')).toBe('₹49')
    expect(pieceOf('DELIVERY_FEE_PAISE', '0')).toBe('₹0')
    expect(pieceOf('FREE_DELIVERY_FROM_PAISE', '15000000')).toBe('₹1,50,000')
    expect(pieceOf('FREE_DELIVERY_FROM_PAISE', null)).toBe('none')
    expect(
      changeInWords('DELIVERY_FEE_CHANGED', change('FREE_DELIVERY_FROM_PAISE', null, '50000')),
    ).toEqual(['from ', 'none', ' to ', '₹500'])
  })

  // W8
  it('write the parts of the rule of Cash on Delivery in rupees and orders', () => {
    expect(pieceOf('CASH_MOST_TOTAL_PAISE', '5000000')).toBe('₹50,000')
    expect(pieceOf('CASH_MOST_TOTAL_PAISE', '19999999')).toBe('₹1,99,999.99')
    expect(pieceOf('CASH_OPEN_ORDERS_MOST', '2')).toBe('2')
    expect(pieceOf('CASH_FEE_PAISE', '4900')).toBe('₹49')
    expect(pieceOf('CASH_FEE_PAISE', '0')).toBe('₹0')
    expect(
      changeInWords('CASH_ON_DELIVERY_RULE_CHANGED', change('CASH_OPEN_ORDERS_MOST', '2', '1')),
    ).toEqual(['from ', '2', ' to ', '1'])
  })

  it('write what a delivery area covers with the names of the states, and its place in the list', () => {
    expect(
      pieceOf(
        'AREA_COVERS',
        'states GOA, KERALA; districts UTTAR_PRADESH Lucknow, UTTAR_PRADESH Gautam Buddha Nagar; ' +
          '12 pincodes: 226001, 226002, ...; circle 28.610000, 77.210000, 15000 m',
      ),
    ).toBe(
      'states Goa, Kerala; districts Lucknow in Uttar Pradesh, Gautam Buddha Nagar in Uttar Pradesh; ' +
        '12 pincodes: 226001, 226002, ...; circle 28.610000, 77.210000, 15000 m',
    )
    expect(pieceOf('AREA_ORDER', 'FIRST')).toBe('At the top')
    expect(pieceOf('AREA_ORDER', 'LAST')).toBe('At the bottom')
    expect(pieceOf('AREA_ORDER', 'North, South')).toBe('North, South')
    expect(changeInWords('DELIVERY_AREA_CHANGED', change('CASH_ON_DELIVERY', null, 'yes'))).toEqual(
      ['from ', 'No', ' to ', 'Yes'],
    )
  })

  it('write the state of a courier and its tracking page, which may be none', () => {
    expect(changeInWords('COURIER_HIDDEN', change('COURIER_STATUS', 'OFFERED', 'HIDDEN'))).toEqual([
      'from ',
      'Offered for new parcels',
      ' to ',
      'Hidden',
    ])
    expect(
      changeInWords(
        'COURIER_CHANGED',
        change('TRACKING_PAGE', 'https://courier.example/t/{number}', null),
      ),
    ).toEqual(['from ', 'https://courier.example/t/{number}', ' to ', 'none'])
    expect(changeInWords('COURIER_ADDED', change('COURIER_NAME', null, 'Swift'))).toEqual(['Swift'])
  })

  it('show what a removed delivery area covered', () => {
    expect(changeInWords('DELIVERY_AREA_REMOVED', change('AREA_NAME', 'North', null))).toEqual([
      'North',
    ])
  })

  it('write what the shop calls a role, a state, a cause and a country', () => {
    expect(changeInWords('USER_MADE_ADMIN', change('USER_ROLE', 'CUSTOMER', 'ADMIN'))).toEqual([
      'from ',
      'Shopper',
      ' to ',
      'Admin',
    ])
    expect(changeInWords('USER_DISABLED', change('USER_STATUS', 'ACTIVE', 'DISABLED'))).toEqual([
      'from ',
      'Active',
      ' to ',
      'Disabled',
    ])
    expect(pieceOf('STOCK_CAUSE', 'COUNT_CORRECTION')).toBe('Counting correction')
    expect(pieceOf('COUNTRY_OF_ORIGIN', 'IN')).toBe('India')
  })

  it('write a list as Java wrote it without its brackets', () => {
    expect(pieceOf('SPEC_CHOICES', '[Black, Blue]')).toBe('Black, Blue')
    expect(pieceOf('SKU_OPTIONS', '[]')).toBe('none')
  })

  /** A value that nobody expected is still shown, rather than hidden or turned into a wrong word. */
  it('show a value without words as it was written', () => {
    expect(pieceOf('USER_ROLE', 'OWNER')).toBe('OWNER')
    expect(pieceOf('PRICE_PAISE', 'a lot')).toBe('a lot')
    expect(pieceOf('DELIVERY_DAYS', '4 to 2')).toBe('4 to 2')
    expect(pieceOf('SKU_ACTIVE', 'maybe')).toBe('maybe')
    expect(pieceOf('CATEGORY_NAME', 'Phones')).toBe('Phones')
  })

  /** W7 of docs/design/test/issue-436-category-picture.md. */
  it("name a category's icon in words, and tell two pictures apart", () => {
    expect(changeInWords('CATEGORY_CHANGED', change('CATEGORY_ICON', null, 'PHONE'))).toEqual([
      'from ',
      'none',
      ' to ',
      'Phones',
    ])
    expect(pieceOf('CATEGORY_ICON', 'AIR_CONDITIONER')).toBe('Air conditioners and coolers')
    expect(pieceOf('CATEGORY_ICON', 'ROBOT')).toBe('ROBOT')
    expect(pieceOf('CATEGORY_PICTURE', '019b5a2c-7d1e-7c3a-9f00-1a2b3c4d5e6f')).toBe(
      'the picture 3c4d5e6f',
    )
    expect(pieceOf('CATEGORY_PICTURE', null)).toBe('none')
  })

  it('say what an empty value means', () => {
    expect(pieceOf('SPEC_UNIT', null)).toBe('none')
    expect(pieceOf('CATEGORY_PARENT', null)).toBe('the top of the list')
    expect(pieceOf('CATEGORY_NAME', null)).toBe('nothing')
  })

  it('lead to the page of a category or a brand that a value names', () => {
    expect(
      changeInWords('PRODUCT_CHANGED', change('PRODUCT_CATEGORY', 'phones', 'tablets')),
    ).toEqual([
      'from ',
      { text: 'the old category', href: '/admin/categories/phones' },
      ' to ',
      { text: 'the new category', href: '/admin/categories/tablets' },
    ])
    expect(changeInWords('PRODUCT_ADDED', change('PRODUCT_BRAND', null, 'acme'))).toEqual([
      { text: 'the brand', href: '/admin/brands/acme' },
    ])
  })

  it('show what something became when it was added, and what it was when it was deleted', () => {
    expect(changeInWords('BRAND_ADDED', change('BRAND_NAME', null, 'Acme'))).toEqual(['Acme'])
    expect(changeInWords('BRAND_DELETED', change('BRAND_NAME', 'Acme', null))).toEqual(['Acme'])
    expect(changeInWords('PRODUCT_CHANGED', change('MAKER', null, 'Acme'))).toEqual([
      'from ',
      'none',
      ' to ',
      'Acme',
    ])
    expect(changeInWords('PRODUCT_CHANGED', change('MAKER', 'Acme', null))).toEqual([
      'from ',
      'Acme',
      ' to ',
      'none',
    ])
  })

  it('show a value that has no before alone, such as the cause of an adjustment', () => {
    expect(changeInWords('STOCK_ADJUSTED', change('STOCK_CAUSE', null, 'DAMAGED'))).toEqual([
      'Damaged',
    ])
    expect(changeInWords('PINCODES_IMPORTED', change('PINCODES_CHANGED', null, '12'))).toEqual([
      '12',
    ])
  })

  it('find a value long when it does not fit a line of a phone', () => {
    expect(isLong(change('DESCRIPTION', 'x'.repeat(80), 'y'))).toBe(false)
    expect(isLong(change('DESCRIPTION', 'x'.repeat(81), 'y'))).toBe(true)
    expect(isLong(change('DESCRIPTION', null, 'y'.repeat(81)))).toBe(true)
  })
})

describe('who did it', () => {
  const names = new Map([['asha', 'Asha Mishra']])

  it('names an admin, and says so when their account is gone', () => {
    expect(actorOf(entry({ actor: 'ADMIN', actorId: 'asha' }), names)).toBe('Asha Mishra')
    expect(actorOf(entry({ actor: 'ADMIN', actorId: 'gone' }), names)).toBe(
      'An admin whose account no longer exists',
    )
  })

  it('never names a shopper, even one whose name is known', () => {
    expect(actorOf(entry({ actor: 'CUSTOMER', actorId: 'asha' }), names)).toBe('A shopper')
  })

  it('says who it was when nobody signed in did it', () => {
    expect(actorOf(entry({ actor: 'STRANGER', actorId: null }), names)).toBe(
      'Somebody who was not signed in',
    )
    expect(actorOf(entry({ actor: 'SHOP', actorId: null }), names)).toBe('The shop itself')
    expect(actorOf(entry({ actor: 'OPERATOR', actorId: null }), names)).toBe(
      "A command on the shop's computer",
    )
  })
})

describe('what it was done to', () => {
  const about = (action: Action, subject: string | null) => subjectOf(entry({ action, subject }))

  it('leads to the page of an account, a category, a brand, a product, a delivery area or a courier', () => {
    expect(about('USER_DISABLED', 'priya')).toEqual({
      text: 'The account',
      href: '/admin/users/priya',
    })
    expect(about('CATEGORY_CHANGED', 'phones')).toEqual({
      text: 'The category',
      href: '/admin/categories/phones',
    })
    expect(about('BRAND_RENAMED', 'acme')).toEqual({
      text: 'The brand',
      href: '/admin/brands/acme',
    })
    expect(about('PRODUCT_PUBLISHED', 'galaxy')).toEqual({
      text: 'The product',
      href: '/admin/products/galaxy',
    })
    expect(about('DELIVERY_AREA_CHANGED', 'north')).toEqual({
      text: 'The delivery area',
      href: '/admin/delivery-areas/north',
    })
    expect(about('DELIVERY_AREA_ADDED', 'north')).toEqual({
      text: 'The delivery area',
      href: '/admin/delivery-areas/north',
    })
    expect(about('DELIVERY_AREAS_REORDERED', null)).toEqual({
      text: 'Delivery areas',
      href: '/admin/delivery-areas',
    })
    for (const action of ['COURIER_ADDED', 'COURIER_CHANGED', 'COURIER_HIDDEN'] as const) {
      expect(about(action, 'swift')).toEqual({ text: 'The courier', href: '/admin/couriers/swift' })
    }
  })

  it('names an order by its number, with a link to its page', () => {
    for (const action of [
      'ORDER_STATUS_CHANGED',
      'ORDER_CASH_COLLECTED',
      'ORDER_CASH_PAID_BACK',
      'ORDER_TRACKING_CORRECTED',
    ] as const) {
      expect(about(action, 'PK2612-00042')).toEqual({
        text: 'Order PK2612-00042',
        href: '/admin/orders/PK2612-00042',
      })
    }
  })

  it('names the state of an entry from before delivery areas, whose page is gone', () => {
    expect(about('DELIVERY_ZONE_CHANGED', 'UTTAR_PRADESH')).toEqual({
      text: 'Delivery to Uttar Pradesh',
    })
  })

  it('leads nowhere for what was deleted, or has no page of its own', () => {
    expect(about('PRODUCT_DELETED', 'galaxy')).toBeNull()
    expect(about('CATEGORY_DELETED', 'phones')).toBeNull()
    expect(about('SKU_CHANGED', 'version')).toBeNull()
    expect(about('STOCK_RECEIVED', 'version')).toBeNull()
    expect(about('SPEC_FIELD_CHANGED', 'field')).toBeNull()
    expect(about('PICTURE_UPLOADED', 'picture')).toBeNull()
    expect(about('DELIVERY_ZONE_CHANGED', 'ATLANTIS')).toBeNull()
    expect(about('DELIVERY_AREA_REMOVED', 'north')).toBeNull()
  })

  it('leads to the page of the low stock limit, which is one for the whole shop', () => {
    expect(about('LOW_STOCK_LIMIT_CHANGED', null)).toEqual({
      text: 'Low stock',
      href: '/admin/low-stock',
    })
  })

  it('leads to the page of the delivery fee, which is one for the whole shop', () => {
    expect(about('DELIVERY_FEE_CHANGED', null)).toEqual({
      text: 'Delivery fee',
      href: '/admin/delivery-fee',
    })
  })

  it('leads to the page of Cash on Delivery, whose rule is one for the whole shop', () => {
    expect(about('CASH_ON_DELIVERY_RULE_CHANGED', null)).toEqual({
      text: 'Cash on Delivery',
      href: '/admin/cash-on-delivery',
    })
  })

  it('says when too many wrong passwords were for an address without an account', () => {
    expect(about('USER_SIGN_IN_BLOCKED', null)).toEqual({
      text: 'An email address without an account',
    })
    expect(about('USER_SIGN_IN_BLOCKED', 'priya')).toEqual({
      text: 'The account',
      href: '/admin/users/priya',
    })
  })
})
