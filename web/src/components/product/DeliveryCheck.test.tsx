// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { hydrateRoot } from 'react-dom/client'
import { renderToString } from 'react-dom/server'
import { afterEach, expect, it, vi } from 'vitest'
import type { Estimate } from '@/lib/delivery'
import { standInApi } from '@/test/api'
import { DeliveryCheck } from './DeliveryCheck'

afterEach(() => {
  cleanup()
  localStorage.clear()
  sessionStorage.clear()
})

const ESTIMATE = '/api/v1/delivery-estimate'

const answerFor = (
  pincode: string,
  outcome: Estimate['outcome'] = 'IN_DAYS',
  cashOnDelivery = false,
): Estimate => ({
  pincode,
  outcome,
  district: outcome === 'UNKNOWN_PINCODE' ? null : 'Lucknow',
  state: outcome === 'UNKNOWN_PINCODE' ? null : 'UTTAR_PRADESH',
  fewestDays: outcome === 'IN_DAYS' ? 2 : null,
  mostDays: outcome === 'IN_DAYS' ? 4 : null,
  cashOnDelivery,
})

const field = () => screen.getByLabelText<HTMLInputElement>('Delivery to your pincode')
const said = () => screen.getByRole('status').textContent
/** Each sentence of the status region. */
const sentences = () =>
  [...screen.getByRole('status').querySelectorAll('p')]
    .map((line) => line.textContent)
    .filter(Boolean)

async function check(pincode: string) {
  await userEvent.clear(field())
  if (pincode) await userEvent.type(field(), pincode)
  await userEvent.click(screen.getByRole('button', { name: 'Check' }))
}

it('asks for the number pad, takes what the browser knows of the address, and six characters', () => {
  render(<DeliveryCheck />)

  expect(field().inputMode).toBe('numeric')
  expect(field().autocomplete).toBe('postal-code')
  expect(field().maxLength).toBe(6)
  expect(said()).toBe('')
})

it.each([
  ['IN_DAYS', 'Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.'],
  ['NOT_DELIVERED', 'We do not deliver to Lucknow, Uttar Pradesh yet. Try another address.'],
  ['NOT_DECIDED', 'We cannot say yet how long delivery to Lucknow, Uttar Pradesh takes.'],
  ['UNKNOWN_PINCODE', 'We do not know the pincode 226001. Check it, or try another address.'],
] as const)(
  'says the answer %s in the status region, so that a screen reader says it',
  async (outcome, sentence) => {
    const api = standInApi()
    api.answers('get', ESTIMATE, (asked) => answerFor(asked.get('pincode')!, outcome))
    render(<DeliveryCheck />)

    await check('226001')

    await vi.waitFor(() => expect(said()).toBe(sentence))
    expect(api.calls).toEqual([`GET ${ESTIMATE}?pincode=226001`])
    expect(field().getAttribute('aria-invalid')).toBeNull()
  },
)

it('says that it is checking while the answer comes', async () => {
  const api = standInApi()
  let answer!: () => void
  const came = new Promise<void>((resolve) => (answer = resolve))
  api.answers('get', ESTIMATE, (asked) => answerFor(asked.get('pincode')!))
  vi.stubGlobal('fetch', async (request: Request) => {
    await came
    return Response.json(answerFor(new URL(request.url).searchParams.get('pincode')!))
  })
  render(<DeliveryCheck />)

  await check('226001')

  expect(said()).toBe('Checking delivery to 226001...')
  expect(screen.getByRole('button', { name: 'Check' }).getAttribute('aria-busy')).toBe('true')
  answer()
  await vi.waitFor(() => expect(said()).toBe('Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.'))
})

it.each(['', '22600', '022600', '22600a', '२२६००१'])(
  'catches "%s" before it asks the shop, and marks the field',
  async (typed) => {
    const api = standInApi()
    render(<DeliveryCheck />)

    await check(typed)

    expect(screen.getByText('A pincode has six digits and does not begin with 0.')).toBeTruthy()
    expect(field().getAttribute('aria-invalid')).toBe('true')
    expect(field().getAttribute('aria-describedby')).toBeTruthy()
    expect(document.activeElement).toBe(field())
    expect(api.calls).toEqual([])
    expect(said()).toBe('')
  },
)

/** A browser that fills in the address may bring a space along. */
it('takes a pincode with spaces around it', async () => {
  const api = standInApi()
  api.answers('get', ESTIMATE, (asked) => answerFor(asked.get('pincode')!))
  render(<DeliveryCheck />)

  fireEvent.change(field(), { target: { value: ' 226001 ' } })
  await userEvent.click(screen.getByRole('button', { name: 'Check' }))

  await vi.waitFor(() => expect(said()).toMatch(/in 2 to 4 days/))
  expect(api.calls).toEqual([`GET ${ESTIMATE}?pincode=226001`])
})

it('takes away the answer for another pincode when the next one is wrong', async () => {
  const api = standInApi()
  api.answers('get', ESTIMATE, (asked) => answerFor(asked.get('pincode')!))
  render(<DeliveryCheck />)
  await check('226001')
  await vi.waitFor(() => expect(said()).toMatch(/in 2 to 4 days/))

  await check('22600')

  expect(screen.getByText('A pincode has six digits and does not begin with 0.')).toBeTruthy()
  expect(said()).toBe('')
})

it('takes away the mistake once a good pincode is checked', async () => {
  const api = standInApi()
  api.answers('get', ESTIMATE, (asked) => answerFor(asked.get('pincode')!))
  render(<DeliveryCheck />)
  await check('22600')

  await check('226001')

  await vi.waitFor(() => expect(said()).toBe('Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.'))
  expect(screen.queryByText(/six digits/)).toBeNull()
  expect(field().getAttribute('aria-invalid')).toBeNull()
})

it.each([
  ['the shop fails', 'service_unavailable', 503],
  ['too many questions', 'rate_limited', 429],
  ['a refusal', 'validation_failed', 400],
] as const)('never promises days when %s', async (_, code, status) => {
  const api = standInApi()
  api.refuses('get', ESTIMATE, code, status)
  render(<DeliveryCheck />)

  await check('226001')

  await vi.waitFor(() =>
    expect(said()).toBe('We could not check delivery just now. Try again in a moment.'),
  )
})

it('says the same when no answer comes at all', async () => {
  standInApi()
  vi.stubGlobal('fetch', () => Promise.reject(new TypeError('offline')))
  render(<DeliveryCheck />)

  await check('226001')

  await vi.waitFor(() =>
    expect(said()).toBe('We could not check delivery just now. Try again in a moment.'),
  )
})

it('checks again for another pincode, and keeps nothing on the device', async () => {
  const api = standInApi()
  api.answers('get', ESTIMATE, (asked) =>
    answerFor(
      asked.get('pincode')!,
      asked.get('pincode') === '226001' ? 'IN_DAYS' : 'NOT_DELIVERED',
    ),
  )
  render(<DeliveryCheck />)

  await check('226001')
  await vi.waitFor(() => expect(said()).toMatch(/in 2 to 4 days/))
  await check('194101')

  await vi.waitFor(() => expect(said()).toMatch(/We do not deliver/))
  expect(api.calls).toHaveLength(2)
  expect(localStorage.length + sessionStorage.length).toBe(0)
  expect(document.cookie).toBe('')
})

it('cannot be pressed before the script runs, and says that checking needs it', async () => {
  const place = document.createElement('div')
  document.body.append(place)

  place.innerHTML = renderToString(<DeliveryCheck />)
  expect(place.querySelector('button')!.disabled).toBe(true)
  const without = place.querySelector('.noscript\\:block')!
  expect(without.textContent).toBe('Checking delivery needs JavaScript.')
  expect(without.classList).toContain('hidden')

  const root = await act(() => Promise.resolve(hydrateRoot(place, <DeliveryCheck />)))

  expect(place.querySelector('button')!.disabled).toBe(false)
  act(() => root.unmount())
  place.remove()
})

it('says that Cash on Delivery is available, in the same region, where admins offer it', async () => {
  const api = standInApi()
  api.answers('get', ESTIMATE, (asked) =>
    answerFor(asked.get('pincode')!, 'IN_DAYS', asked.get('pincode') === '999001'),
  )
  render(<DeliveryCheck />)
  expect(document.body.textContent).not.toMatch(/cash/i)

  await check('999001')

  await vi.waitFor(() =>
    expect(sentences()).toEqual([
      'Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.',
      'Cash on Delivery is available.',
    ]),
  )

  await check('999002')

  await vi.waitFor(() =>
    expect(sentences()).toEqual(['Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.']),
  )
  expect(document.body.textContent).not.toMatch(/cash/i)
})

it('takes the Cash on Delivery line away after a mistake, and while it checks', async () => {
  const api = standInApi()
  api.answers('get', ESTIMATE, (asked) => answerFor(asked.get('pincode')!, 'IN_DAYS', true))
  render(<DeliveryCheck />)
  await check('999001')
  await vi.waitFor(() => expect(sentences()).toContain('Cash on Delivery is available.'))

  await check('09999')

  expect(sentences()).toEqual([])
  await check('999001')
  await vi.waitFor(() => expect(sentences()).toContain('Cash on Delivery is available.'))
  let answer!: () => void
  const came = new Promise<void>((resolve) => (answer = resolve))
  vi.stubGlobal('fetch', async (request: Request) => {
    await came
    return Response.json(answerFor(new URL(request.url).searchParams.get('pincode')!, 'IN_DAYS'))
  })

  await check('999002')

  expect(sentences()).toEqual(['Checking delivery to 999002...'])
  answer()
  await vi.waitFor(() =>
    expect(sentences()).toEqual(['Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.']),
  )
})

it('never says Cash on Delivery where the shop does not deliver, even when the answer has it', async () => {
  const api = standInApi()
  api.answers('get', ESTIMATE, (asked) => answerFor(asked.get('pincode')!, 'NOT_DELIVERED', true))
  render(<DeliveryCheck />)

  await check('999001')

  await vi.waitFor(() => expect(said()).toMatch(/We do not deliver/))
  expect(document.body.textContent).not.toMatch(/cash/i)
})
