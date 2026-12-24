// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { afterEach, describe, expect, it } from 'vitest'
import { SHOWN, WAITING } from '@/test/orders'
import { Confirmation } from './Confirmation'

afterEach(cleanup)

const show = (order = SHOWN) => render(<Confirmation order={order} />)
const heading = () => screen.getByRole('heading', { level: 1 }).textContent
const text = () => document.body.textContent ?? ''
const sums = () => {
  const list = within(screen.getByRole('region', { name: 'What it costs' }))
  return list
    .getAllByRole('term')
    .map((term) => `${term.textContent}: ${term.nextSibling?.textContent}`)
}

describe('where the order stands', () => {
  // P2
  it('thanks for an order paid in cash, and says what to pay at the door and when it comes', () => {
    show()

    expect(heading()).toBe('Thank you, your order is placed')
    expect(text()).toContain('Your order number is PK2612-00042, placed on 23 December 2026.')
    expect(text()).toContain('You pay ₹61,046.50 in cash when the parcel comes.')
    expect(text()).toContain('We deliver it in 2 to 4 days.')
    expect(text()).toContain('We also send this to you by email.')
  })

  it('says nothing of cash for an order that is paid', () => {
    show({ ...WAITING, status: 'CONFIRMED', payNow: 'NOT_WAITING', payBefore: null })

    expect(heading()).toBe('Thank you, your order is placed')
    expect(text()).not.toContain('cash')
    expect(text()).toContain('We deliver it in 2 to 4 days.')
  })

  // P3
  it('says that an order paid online waits for its payment, and promises nothing yet', () => {
    show(WAITING)

    expect(heading()).toBe('Your order waits for its payment')
    expect(text()).toContain('When your payment is through, we send you an email.')
    expect(text()).not.toContain('cash')
    expect(text()).not.toContain('We deliver it')
    expect(text()).not.toContain('Thank you')
  })

  // W6 of docs/design/test/issue-141-retry-payment.md
  it('offers to pay an order that waits, below what happens when it is paid', () => {
    show(WAITING)

    const pay = screen.getByRole('link', { name: 'Pay now' })
    expect(pay.getAttribute('href')).toBe('/orders/PK2612-00043/pay')
    expect(text()).toContain(
      'When your payment is through, we send you an email.Your order waits for its payment until 12:40 am.Pay now',
    )
  })

  // W6
  it('offers no payment for an order that is paid, or whose time to pay is over', () => {
    show({ ...WAITING, status: 'CONFIRMED', payNow: 'NOT_WAITING', payBefore: null })
    expect(screen.queryByRole('link', { name: 'Pay now' })).toBeNull()
    cleanup()

    show({ ...WAITING, payNow: 'TOO_LATE' })
    expect(screen.queryByRole('link', { name: 'Pay now' })).toBeNull()
    expect(text()).toContain('The time to pay for this order is over.')
  })

  // P4
  it('never thanks for an order that is cancelled', () => {
    show({ ...SHOWN, status: 'CANCELLED' })

    expect(heading()).toBe('This order is cancelled')
    expect(text()).not.toContain('Thank you')
    expect(text()).not.toContain('We deliver it')
    expect(text()).not.toContain('in cash when the parcel comes')
  })

  it.each(['PACKED', 'SHIPPED'] as const)(
    'says when an order that is %s comes, as for one that is confirmed',
    (status) => {
      show({ ...SHOWN, status })

      expect(heading()).toBe('Thank you, your order is placed')
      expect(text()).toContain('We deliver it in 2 to 4 days.')
    },
  )

  it.each(['DELIVERED', 'RTO', 'RETURN_REQUESTED', 'RETURNED'] as const)(
    'promises nothing more for an order that is %s',
    (status) => {
      show({ ...SHOWN, status })

      expect(text()).toContain('Your order number is PK2612-00042')
      expect(text()).not.toContain('We deliver it')
      expect(text()).not.toContain('in cash when the parcel comes')
    },
  )
})

describe('the sums', () => {
  // P5
  it('shows the fee for cash on its own line, and delivery that costs nothing as free', () => {
    show()

    expect(sums()).toEqual([
      '3 items: ₹60,997.50',
      'Delivery: Free',
      'Cash on Delivery fee: ₹49',
      'Total: ₹61,046.50',
    ])
  })

  it('shows a discount and a fee of delivery, and no fee for cash for an order paid online', () => {
    show(WAITING)

    expect(sums()).toEqual([
      '3 items: ₹60,997.50',
      'Discount: -₹1,000',
      'Delivery: ₹50',
      'Total: ₹60,047.50',
    ])
  })

  // P6
  it('says the GST that the total holds, inside the state and to another', () => {
    show()
    expect(text()).toContain('Inclusive of GST: CGST ₹4,653.23 and SGST ₹4,653.22.')
    cleanup()

    show(WAITING)
    expect(text()).toContain('Inclusive of GST: IGST ₹9,159.80.')
    expect(text()).not.toContain('CGST')
  })
})

describe('the order', () => {
  // P7
  it('lists each line as it was bought, with no link to a product', () => {
    show()

    const lines = within(screen.getByRole('region', { name: 'What you ordered' })).getAllByRole(
      'listitem',
    )
    expect(lines.map((line) => line.textContent)).toEqual([
      'SamsungGalaxy A56, Black, 128 GBQuantity 2 at ₹29,999 each₹59,998',
      'SpigenClear CaseQuantity 1 at ₹999.50 each₹999.50',
    ])
    // P15: the only links lead on shopping and to the list of orders, none to a product.
    expect(screen.getAllByRole('link').map((link) => link.getAttribute('href'))).toEqual([
      '/',
      '/account/orders',
    ])
    expect(screen.getByRole('link', { name: 'Go on shopping' })).toBeDefined()
    expect(screen.getByRole('link', { name: 'All your orders' })).toBeDefined()
  })

  it('says where the parcel goes, as on a parcel', () => {
    show()

    const address = within(screen.getByRole('region', { name: 'Deliver to' }))
    expect(
      [...address.getByText('Priya Sharma').parentElement!.children].map(
        (line) => line.textContent,
      ),
    ).toEqual([
      'Priya Sharma',
      'Flat 4B, Lotus Apartments',
      'Hazratganj',
      'Lucknow 226001',
      'Uttar Pradesh',
      'Phone 98765 43210',
    ])
  })

  it('shows what a shopper or an admin typed as text, never as markup', () => {
    const typed = '<img src=x onerror="alert(1)">'
    show({
      ...SHOWN,
      lines: [{ ...SHOWN.lines[0]!, name: typed }],
      deliverTo: { ...SHOWN.deliverTo, name: typed },
    })

    expect(document.querySelector('img[src="x"]')).toBeNull()
    expect(text()).toContain(typed)
  })
})
