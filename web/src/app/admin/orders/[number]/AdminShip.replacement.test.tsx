// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ComponentProps } from 'react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { standInApi } from '@/test/api'
import '@/test/dialog'
import { AdminShip } from './AdminShip'

const refresh = vi.hoisted(() => vi.fn())
vi.mock('next/navigation', () => ({ useRouter: () => ({ refresh }) }))

beforeEach(() => void refresh.mockClear())
afterEach(cleanup)

// The ids are those of docs/design/test/issue-435-ship-replacement.md.

type Props = ComponentProps<typeof AdminShip>
type Order = Props['order']

const SHIP = '/api/v1/admin/orders/{number}/replacement-shipment'
const PRESSED = '/api/v1/admin/orders/PK2612-00042/replacement-shipment'
const SALE = '/api/v1/admin/orders/PK2612-00042/shipment'
const SWIFT = '01a2abf3-0000-7000-8000-000000000001'
const TOWN = '01a2abf3-0000-7000-8000-000000000003'
const COURIERS: Props['couriers'] = [
  { id: SWIFT, name: 'Swift Couriers', status: 'OFFERED' },
  { id: TOWN, name: 'Town Post', status: 'OFFERED' },
]
const SHIPPED = {
  number: 'PK2612-00042',
  shippedAt: '2026-12-30T10:00:00Z',
  challanNumber: 'DC/26-27/000001',
  shipment: {
    courier: 'Town Post',
    trackingNumber: 'TP-43',
    trackingLink: null,
    shippedAt: '2026-12-30T10:00:00Z',
  },
}
const DUE: Order = {
  number: 'PK2612-00042',
  status: 'REPLACEMENT_DUE',
  allowedMoves: ['REPLACEMENT_SHIPPED'],
  shipRequest: {
    courierId: SWIFT,
    trackingNumber: 'AWB 123',
    askedBy: 'ramesh',
    askedAt: '2026-12-25T09:00:00Z',
  },
  replacementShipRequest: null,
}
const BEGAN: Order = {
  ...DUE,
  replacementShipRequest: {
    courierId: TOWN,
    trackingNumber: 'TP-43',
    askedBy: 'asha',
    askedAt: '2026-12-30T09:00:00Z',
  },
}
const BEGAN_IN_WORDS =
  'Shipping of the replacement began 30 December 2026 at 2:30 pm with Town Post, tracking number TP-43, and did not finish.'
const NEWS = 'The replacement is shipped. The shopper gets an email with the tracking link.'

const show = (order: Order = DUE, began: string | null = null) =>
  render(<AdminShip order={order} couriers={COURIERS} began={began} replacement />)
const button = () => screen.getByRole('button', { name: 'Ship the replacement' })
const dialog = () => within(screen.getByRole('alertdialog'))
const yes = () => dialog().getByRole('button', { name: 'Ship the replacement' })

async function filledIn() {
  await userEvent.click(button())
  await userEvent.selectOptions(dialog().getByRole('combobox', { name: 'Courier' }), 'Town Post')
  await userEvent.type(dialog().getByRole('textbox', { name: 'Tracking number' }), 'TP-43')
}

// W1
it('ships the replacement only while the API allows it, never as a sale', () => {
  standInApi()
  for (const allowedMoves of [[], ['SHIPPED'], ['REPLACED']] as const) {
    const { container, unmount } = show({ ...DUE, allowedMoves: [...allowedMoves] })
    expect(container.textContent, allowedMoves.join()).toBe('')
    unmount()
  }

  show()
  expect(button().tagName).toBe('BUTTON')
  expect(screen.queryByRole('button', { name: 'Ship this order' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Finish shipping' })).toBeNull()
})

it('says that the delivery challan is issued and that it costs nothing, and ships with the page status', async () => {
  const api = standInApi()
  api.answers('post', SHIP, SHIPPED)
  show()

  await filledIn()
  const asked = screen.getByRole('alertdialog', {
    name: 'Ship the replacement of order PK2612-00042?',
  })
  expect(
    within(asked).getByText(
      'Its delivery challan is issued now, under the GST invoice of the order, and the shopper gets an email with the tracking link. The replacement costs the shopper nothing.',
    ),
  ).toBeTruthy()
  await userEvent.click(yes())

  expect(await screen.findByText(NEWS)).toBeTruthy()
  expect(api.calls.filter((call) => call === `POST ${PRESSED}`)).toHaveLength(1)
  expect(api.calls).not.toContain(`POST ${SALE}`)
  expect(api.sent).toEqual([{ from: 'REPLACEMENT_DUE', courierId: TOWN, trackingNumber: 'TP-43' }])
  expect(api.keys[0]).toMatch(/^[0-9a-f-]{36}$/)
  expect(refresh).toHaveBeenCalledOnce()
})

// W2
it('says how a shipping of the replacement that did not finish began, and finishes it with the same parcel', async () => {
  const api = standInApi()
  api.answers('post', SHIP, SHIPPED)
  show(BEGAN, BEGAN_IN_WORDS)

  expect(screen.getByText(BEGAN_IN_WORDS)).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Ship the replacement' })).toBeNull()
  await userEvent.click(screen.getByRole('button', { name: 'Finish shipping' }))

  await screen.findByText(NEWS)
  expect(api.sent).toEqual([{ from: 'REPLACEMENT_DUE', courierId: TOWN, trackingNumber: 'TP-43' }])
})

// W4
it.each([
  [
    'replacement_out_of_stock',
    'The shop has too few in stock to ship the replacement now. Once more arrive, ship it again.',
    false,
  ],
  [
    'invoice_taken_back',
    'A credit note took this invoice back, so its goods cannot be sent again with a delivery challan.',
    false,
  ],
  [
    'invoice_settings_incomplete',
    'The tax settings lack something that every invoice says. Please fill them in first.',
    false,
  ],
  [
    'order_being_shipped',
    'Shipping of this order began already, so it can only be finished now, as its page shows.',
    true,
  ],
  ['order_status_changed', 'Somebody changed this order since you looked.', true],
] as const)('says why it was refused: %s', async (code, sentence, loadsAgain) => {
  const api = standInApi()
  api.refuses('post', SHIP, code, 409)
  show()
  await filledIn()

  await userEvent.click(yes())

  const alert = await screen.findByRole('alert')
  expect(alert.textContent).toContain(sentence)
  expect(screen.queryByRole('alertdialog')).toBeNull()
  expect(screen.getByRole('status').textContent).toBe('')
  expect(refresh).toHaveBeenCalledTimes(loadsAgain ? 1 : 0)
})

it('offers no shipping of the replacement while the shop offers no courier', () => {
  standInApi()
  render(<AdminShip order={DUE} couriers={[]} replacement />)

  expect(screen.queryByRole('button', { name: 'Ship the replacement' })).toBeNull()
  expect(
    screen.getByText('The shop offers no courier yet, so this replacement cannot be shipped.', {
      exact: false,
    }),
  ).toBeTruthy()
})

// W2 of docs/design/test/issue-431-e-way-bills.md
it('asks for the e-way bill of a replacement that needs one, and sends it', async () => {
  const api = standInApi()
  api.answers('post', SHIP, SHIPPED)
  show({ ...DUE, consignment: { valuePaise: 5_310_000, ewayBillNeeded: true } })

  await filledIn()
  expect(
    dialog().getByText(
      'This parcel is worth ₹53,100 with GST, so it needs an e-way bill. Make it on the e-way bill portal first, then type its twelve digits.',
    ),
  ).toBeTruthy()
  await userEvent.click(yes())
  expect(dialog().getByText('Please type the e-way bill number.')).toBeTruthy()
  await userEvent.type(dialog().getByRole('textbox', { name: 'E-way bill number' }), '431000000002')
  await userEvent.click(yes())

  await screen.findByText(NEWS)
  expect(api.sent).toEqual([
    {
      from: 'REPLACEMENT_DUE',
      courierId: TOWN,
      trackingNumber: 'TP-43',
      ewayBillNumber: '431000000002',
    },
  ])
})

it('asks none for a replacement below the limit, whatever the sale had', async () => {
  const api = standInApi()
  api.answers('post', SHIP, SHIPPED)
  show({
    ...DUE,
    shipRequest: { ...DUE.shipRequest, ewayBillNumber: '431000000001' },
    consignment: { valuePaise: 3_539_882, ewayBillNeeded: false },
  } as Order)

  await filledIn()
  expect(dialog().queryByRole('textbox', { name: 'E-way bill number' })).toBeNull()
  await userEvent.click(yes())

  await screen.findByText(NEWS)
  expect(api.sent).toEqual([{ from: 'REPLACEMENT_DUE', courierId: TOWN, trackingNumber: 'TP-43' }])
})

it("finishes the replacement with its own e-way bill, never the sale's", async () => {
  const api = standInApi()
  api.answers('post', SHIP, SHIPPED)
  show(
    {
      ...BEGAN,
      shipRequest: { ...DUE.shipRequest, ewayBillNumber: '431000000001' },
      replacementShipRequest: { ...BEGAN.replacementShipRequest, ewayBillNumber: '431000000002' },
      consignment: { valuePaise: 5_310_000, ewayBillNeeded: true },
    } as Order,
    BEGAN_IN_WORDS,
  )

  await userEvent.click(screen.getByRole('button', { name: 'Finish shipping' }))

  await screen.findByText(NEWS)
  expect(api.sent).toEqual([
    {
      from: 'REPLACEMENT_DUE',
      courierId: TOWN,
      trackingNumber: 'TP-43',
      ewayBillNumber: '431000000002',
    },
  ])
  expect(api.calls).not.toContain(`POST ${SALE}`)
})
