// @vitest-environment jsdom
import { act, cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import type { Coupon } from '@/lib/coupons'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { CouponForm, termsOf } from './CouponForm'

const router = vi.hoisted(() => ({ refresh: vi.fn(), push: vi.fn() }))
vi.mock('next/navigation', () => ({ useRouter: () => router }))

beforeEach(() => {
  router.refresh.mockClear()
  router.push.mockClear()
})
afterEach(cleanup)

const COUPONS = '/api/v1/admin/promotions/coupons'
const COUPON = '/api/v1/admin/promotions/coupons/{id}'
const TODAY = '2026-12-22'

const DIWALI: Coupon = {
  id: 'c-1',
  version: 4,
  code: 'DIWALI10',
  kind: 'PERCENT',
  percent: 10,
  amountPaise: null,
  minimumOrderPaise: 200000,
  maximumDiscountPaise: 50000,
  startsOn: '2026-12-01',
  endsOn: '2026-12-31',
  totalLimit: 100,
  perShopperLimit: 1,
  uses: 3,
  status: 'ACTIVE',
  standing: 'RUNNING',
  createdAt: '2026-11-30T10:00:00Z',
}

async function fill(label: string, text: string) {
  const field = screen.getByLabelText(label)
  await userEvent.clear(field)
  if (text) await userEvent.type(field, text)
}
const value = (label: string) => screen.getByLabelText<HTMLInputElement>(label).value
const changes = (calls: readonly string[]) => calls.filter((call) => !call.startsWith('GET'))
/** Lets every answer that is on its way arrive, where nothing on the page says that it did. */
const settled = () => act(() => new Promise((done) => setTimeout(done, 50)))

it('asks four numbered questions of a coupon, and a fifth first for the code of a new one', () => {
  standInApi()
  render(<CouponForm coupon={DIWALI} today={TODAY} />)

  const questions = () =>
    within(screen.getByRole('form'))
      .getAllByRole('region')
      .map((box) => box.getAttribute('aria-label'))
  expect(questions()).toEqual([
    'What does it take off?',
    'From which order on?',
    'On which days?',
    'How often?',
  ])
  expect(screen.getByRole('form').getAttribute('aria-label')).toBe('Change the coupon')
  cleanup()

  render(<CouponForm today={TODAY} />)
  expect(questions()).toEqual([
    'What do shoppers type?',
    'What does it take off?',
    'From which order on?',
    'On which days?',
    'How often?',
  ])
  expect(
    within(screen.getByRole('form'))
      .getAllByRole('region')
      .map((box) => box.querySelector('[aria-hidden]')?.textContent),
  ).toEqual(['1', '2', '3', '4', '5'])
})

it('offers the two kinds as tiles, and marks the chosen one', async () => {
  standInApi()
  render(<CouponForm coupon={DIWALI} today={TODAY} />)

  const kinds = screen.getByRole('radiogroup', { name: 'What does it take off?' })
  const [share, amount] = within(kinds).getAllByRole('radio') as HTMLInputElement[]
  expect(share!.closest('label')?.textContent).toBe(
    'A share of the goodsSuch as 10% off, with a most that it takes off.',
  )
  expect(share!.checked).toBe(true)
  expect(share!.closest('label')?.className).toContain('border-primary-dark bg-secondary')
  expect(amount!.closest('label')?.className).toContain('border-border bg-card')
  await userEvent.click(amount!)
  expect(amount!.closest('label')?.className).toContain('border-primary-dark bg-secondary')
  expect(screen.getByLabelText('Amount off in rupees')).toBeTruthy()
})

it('adds a coupon of a share, sends its amounts in paise, and opens its page', async () => {
  const api = standInApi()
  api.answers('post', COUPONS, { id: 'c-9' })
  render(<CouponForm today={TODAY} />)

  await fill('Code', 'newyear15')
  await fill('Share in percent', '15')
  await fill('Most off one order, in rupees (optional)', '750.50')
  await fill('Smallest order, in rupees (optional)', '2,000')
  await fill('All shoppers together (optional)', '500')
  await userEvent.click(screen.getByRole('button', { name: 'Add the coupon' }))

  await vi.waitFor(() => expect(router.push).toHaveBeenCalledWith('/admin/coupons/c-9'))
  expect(changes(api.calls)).toEqual([`POST ${COUPONS}`])
  // The code goes as typed: the API keeps it in capitals.
  expect(api.sent).toEqual([
    {
      code: 'newyear15',
      kind: 'PERCENT',
      percent: 15,
      amountPaise: null,
      minimumOrderPaise: 200000,
      maximumDiscountPaise: 75050,
      startsOn: TODAY,
      endsOn: null,
      totalLimit: 500,
      perShopperLimit: 1,
    },
  ])
})

it('adds an amount off, which has no most and no share', async () => {
  const api = standInApi()
  api.answers('post', COUPONS, { id: 'c-9' })
  render(<CouponForm today={TODAY} />)

  await fill('Code', 'FLAT500')
  await userEvent.click(screen.getByRole('radio', { name: /An amount off the goods/ }))
  expect(screen.queryByLabelText('Share in percent')).toBeNull()
  expect(screen.queryByLabelText('Most off one order, in rupees (optional)')).toBeNull()
  await fill('Amount off in rupees', '500')
  await fill('Last day (optional)', '2026-12-31')
  await fill('One shopper', '2')
  await userEvent.click(screen.getByRole('button', { name: 'Add the coupon' }))

  await vi.waitFor(() => expect(router.push).toHaveBeenCalled())
  expect(api.sent).toEqual([
    {
      code: 'FLAT500',
      kind: 'FIXED',
      percent: null,
      amountPaise: 50000,
      minimumOrderPaise: null,
      maximumDiscountPaise: null,
      startsOn: TODAY,
      endsOn: '2026-12-31',
      totalLimit: null,
      perShopperLimit: 2,
    },
  ])
})

it('asks first before a large discount, and sends nothing when the admin goes back', async () => {
  const api = standInApi()
  api.answers('post', COUPONS, { id: 'c-9' })
  render(<CouponForm today={TODAY} />)

  await fill('Code', 'HALF')
  await fill('Share in percent', '50')
  await userEvent.click(screen.getByRole('button', { name: 'Add the coupon' }))
  const asked = within(await screen.findByRole('alertdialog'))
  expect(asked.getByRole('heading').textContent).toBe('Add a large discount?')
  expect(screen.getByRole('alertdialog').textContent).toContain('50% off the goods.')
  await userEvent.click(asked.getByRole('button', { name: 'Go back' }))
  await settled()

  expect(changes(api.calls)).toEqual([])
  expect(router.push).not.toHaveBeenCalled()

  await userEvent.click(screen.getByRole('button', { name: 'Add the coupon' }))
  await userEvent.click(
    within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Add it' }),
  )
  await vi.waitFor(() => expect(changes(api.calls)).toEqual([`POST ${COUPONS}`]))
})

it('says what is wrong in the browser before it sends anything', async () => {
  const api = standInApi()
  render(<CouponForm today={TODAY} />)

  await fill('Code', 'A B')
  await userEvent.click(screen.getByRole('button', { name: 'Add the coupon' }))
  await settled()

  expect(screen.getByLabelText('Code').getAttribute('aria-invalid')).toBe('true')
  expect(screen.getByText('This does not look right. Please check it.')).toBeTruthy()
  expect(screen.getByText('Please fill this in.')).toBeTruthy()
  expect(changes(api.calls)).toEqual([])
})

it('puts the refusal of a code that exists on the field of the code', async () => {
  standInApi().refuses('post', COUPONS, 'coupon_exists', 409)
  render(<CouponForm today={TODAY} />)

  await fill('Code', 'DIWALI10')
  await fill('Share in percent', '10')
  await userEvent.click(screen.getByRole('button', { name: 'Add the coupon' }))

  expect(
    await screen.findByText(
      'There is a coupon with this code already. Please choose another code.',
    ),
  ).toBeTruthy()
  expect(document.activeElement).toBe(screen.getByLabelText('Code'))
  expect(router.push).not.toHaveBeenCalled()
})

it('shows the terms of a coupon, without its code, and saves a change with the version that it showed', async () => {
  const api = standInApi()
  api.answers('put', COUPON, undefined)
  render(<CouponForm coupon={DIWALI} today={TODAY} />)

  expect(screen.queryByLabelText('Code')).toBeNull()
  expect(value('Share in percent')).toBe('10')
  expect(value('Most off one order, in rupees (optional)')).toBe('500')
  expect(value('Smallest order, in rupees (optional)')).toBe('2000')
  expect(value('First day')).toBe('2026-12-01')
  expect(value('Last day (optional)')).toBe('2026-12-31')
  expect(value('All shoppers together (optional)')).toBe('100')
  await fill('All shoppers together (optional)', '200')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))

  expect(
    (
      await screen.findByText(
        'Saved. 10% off the goods, at most ₹500, for goods of ₹2,000 or more.',
      )
    ).getAttribute('role'),
  ).toBe('status')
  expect(changes(api.calls)).toEqual(['PUT /api/v1/admin/promotions/coupons/c-1?version=4'])
  expect(api.sent).toEqual([
    {
      kind: 'PERCENT',
      percent: 10,
      amountPaise: null,
      minimumOrderPaise: 200000,
      maximumDiscountPaise: 50000,
      startsOn: '2026-12-01',
      endsOn: '2026-12-31',
      totalLimit: 200,
      perShopperLimit: 1,
    },
  ])
  expect(router.refresh).toHaveBeenCalledOnce()
})

it('puts a limit below the uses so far on the field of the limit', async () => {
  standInApi().refuses('put', COUPON, 'coupon_limit_below_uses', 409)
  render(<CouponForm coupon={DIWALI} today={TODAY} />)

  await fill('All shoppers together (optional)', '2')
  await userEvent.click(screen.getByRole('button', { name: 'Save' }))

  expect(
    await screen.findByText(
      'More orders have used this coupon already. Please choose a limit of at least as many.',
    ),
  ).toBeTruthy()
  expect(document.activeElement).toBe(screen.getByLabelText('All shoppers together (optional)'))
  expect(router.refresh).not.toHaveBeenCalled()
})

it('turns empty fields into no limit, and leaves out the fields of the other kind', () => {
  expect(
    termsOf(
      {
        percent: '12',
        amountPaise: '500',
        maximumDiscountPaise: ' ',
        minimumOrderPaise: '',
        startsOn: TODAY,
        endsOn: '',
        totalLimit: '',
        perShopperLimit: '3',
      },
      'PERCENT',
    ),
  ).toEqual({
    kind: 'PERCENT',
    percent: 12,
    amountPaise: null,
    minimumOrderPaise: null,
    maximumDiscountPaise: null,
    startsOn: TODAY,
    endsOn: null,
    totalLimit: null,
    perShopperLimit: 3,
  })
  expect(
    termsOf(
      {
        percent: '12',
        amountPaise: '500',
        maximumDiscountPaise: '300',
        startsOn: TODAY,
        perShopperLimit: '1',
      },
      'FIXED',
    ),
  ).toMatchObject({ kind: 'FIXED', percent: null, amountPaise: 50000, maximumDiscountPaise: null })
})
