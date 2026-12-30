'use client'

import { useRouter } from 'next/navigation'
import { useRef, useState, useSyncExternalStore } from 'react'
import { Button } from '@/components/ui/Button'
import { ConfirmDialog } from '@/components/ui/ConfirmDialog'
import { Field, FormAlert, Input, Select } from '@/components/ui/Field'
import { TextLink } from '@/components/ui/TextLink'
import {
  offered,
  shipAsAdmin,
  shipReplacementAsAdmin,
  type AdminShipAsked,
  type Courier,
} from '@/lib/admin-ship'
import { ApiError } from '@/lib/api/errors'
import { explain, mistakesIn } from '@/lib/api/explain'
import { formatPaise } from '@/lib/format'
import type { AdminOrder } from '../words'

type Shippable = Pick<
  AdminOrder,
  'number' | 'status' | 'allowedMoves' | 'shipRequest' | 'replacementShipRequest' | 'consignment'
>

/**
 * Refusals after which the page loads the order again, to show where it stands now, and the couriers, of which one
 * was hidden or gone since the page was loaded.
 */
const LOAD_AGAIN = new Set<string>([
  'order_status_changed',
  'illegal_transition',
  'order_being_shipped',
  'courier_hidden',
  'courier_not_found',
  // The page did not ask for the e-way bill that the parcel needs: it reads again what the parcel is worth (#431).
  'eway_bill_needed',
])

/**
 * The words of each kind of parcel: the sale's (#149), and the replacement of an order whose return was accepted with
 * one (#435), which carries a delivery challan and costs the shopper nothing.
 */
const WORDS = {
  sale: {
    move: 'SHIPPED',
    button: 'Ship this order',
    title: (number: string) => `Ship order ${number}?`,
    confirm: 'Ship the order',
    what: 'Its GST invoice is issued now, and the shopper gets an email with the tracking link. A shipped order cannot be cancelled.',
    news: 'The order is shipped. The shopper gets an email with the tracking link.',
    none: 'The shop offers no courier yet, so this order cannot be shipped.',
  },
  replacement: {
    move: 'REPLACEMENT_SHIPPED',
    button: 'Ship the replacement',
    title: (number: string) => `Ship the replacement of order ${number}?`,
    confirm: 'Ship the replacement',
    what: 'Its delivery challan is issued now, under the GST invoice of the order, and the shopper gets an email with the tracking link. The replacement costs the shopper nothing.',
    news: 'The replacement is shipped. The shopper gets an email with the tracking link.',
    none: 'The shop offers no courier yet, so this replacement cannot be shipped.',
  },
} as const

/**
 * The replacement's units were given back since its return was accepted, and too few are free to hold them again. The
 * sentence of the code speaks of a return that waits, which may still end with a refund instead.
 */
const REPLACEMENT_OUT_OF_STOCK =
  'The shop has too few in stock to ship the replacement now. Once more arrive, ship it again.'

/** As many signs as a tracking number has, counted as the browser counts them. */
const LONGEST_NUMBER = 40

/** As many signs as the API takes for an e-way bill number: its twelve digits, with room for spaces (#431). */
const LONGEST_EWAY_BILL = 20

type Missing = { courier?: string; trackingNumber?: string; ewayBillNumber?: string }

/**
 * "Ship this order" (#149), while the API says that an admin may ship it: once it is packed. It asks for the courier
 * and the tracking number, and the API then issues the invoice, records the parcel, sells the units and emails the
 * shopper. A shipping that began and did not finish shows what it began with, and "Finish shipping" sends the same
 * parcel again. The server decides everything; this only asks it and tells what it said.
 *
 * With `replacement`, the same for the replacement of an order whose return was accepted with one (#435):
 * "Ship the replacement", while the API allows REPLACEMENT_SHIPPED, which issues its delivery challan instead.
 *
 * A parcel that the API says needs an e-way bill (#431) asks for its number too, with what the parcel is worth, and
 * "Finish shipping" sends the number that the shipping began with.
 *
 * @param couriers every courier of the shop. A new parcel goes with one that the shop offers
 * @param began how a shipping that did not finish began, in the words of the server, which writes the moment as people
 *     in India read it. Null when the order has no ship request
 * @param replacement ships the replacement's parcel, not the sale's
 */
export function AdminShip({
  order,
  couriers,
  began = null,
  replacement = false,
}: {
  order: Shippable
  couriers: readonly Courier[]
  began?: string | null
  replacement?: boolean
}) {
  const router = useRouter()
  const [asking, setAsking] = useState(false)
  const [pending, setPending] = useState(false)
  const [courier, setCourier] = useState('')
  const [trackingNumber, setTrackingNumber] = useState('')
  const [ewayBill, setEwayBill] = useState('')
  const [missing, setMissing] = useState<Missing>({})
  const [mistake, setMistake] = useState('')
  const [news, setNews] = useState('')
  // One key for each dialog, and one for each press of "Finish shipping" that got an answer.
  const key = useRef('')
  const canPress = useSyncExternalStore(
    nothingToWatch,
    () => true,
    () => false,
  )
  const words = replacement ? WORDS.replacement : WORDS.sale
  const allowed = order.allowedMoves.includes(words.move)
  const request = (replacement ? order.replacementShipRequest : order.shipRequest) ?? null
  const choices = offered(couriers)
  const consignment = order.consignment ?? null
  const needsEwayBill = consignment?.ewayBillNeeded === true

  function ask() {
    if (!canPress) return
    key.current = crypto.randomUUID()
    setCourier('')
    setTrackingNumber('')
    setEwayBill('')
    setMissing({})
    setMistake('')
    setAsking(true)
  }

  async function send(asked: AdminShipAsked) {
    setPending(true)
    setMistake('')
    try {
      await (replacement ? shipReplacementAsAdmin : shipAsAdmin)(order.number, asked, key.current)
      setAsking(false)
      setNews(words.news)
      router.refresh()
    } catch (error) {
      const found = mistakesIn(error, [
        'courierId',
        'trackingNumber',
        'number',
        'ewayBillNumber',
      ] as const)
      const onNumber = found.fields.trackingNumber ?? found.fields.number
      // An e-way bill's mistake stands under its field, when the dialog shows it.
      const onEwayBill = needsEwayBill ? found.fields.ewayBillNumber : undefined
      if (asking && (found.fields.courierId || onNumber || onEwayBill)) {
        setMissing({
          courier: found.fields.courierId,
          trackingNumber: onNumber,
          ewayBillNumber: onEwayBill,
        })
        return
      }
      setMistake(
        replacement && error instanceof ApiError && error.code === 'replacement_out_of_stock'
          ? REPLACEMENT_OUT_OF_STOCK
          : explain(error),
      )
      // A refusal stays a refusal, so the dialog closes. Without an answer, the same key can go again.
      if (error instanceof ApiError && error.status >= 400 && error.status < 500) {
        setAsking(false)
        key.current = ''
        if (LOAD_AGAIN.has(error.code)) router.refresh()
      }
    } finally {
      setPending(false)
    }
  }

  async function confirm() {
    const lacking: Missing = {
      courier: courier === '' ? 'Please choose the courier.' : undefined,
      trackingNumber: trackingNumber.trim() === '' ? 'Please type the tracking number.' : undefined,
      ewayBillNumber:
        needsEwayBill && ewayBill.trim() === '' ? 'Please type the e-way bill number.' : undefined,
    }
    setMissing(lacking)
    if (lacking.courier || lacking.trackingNumber || lacking.ewayBillNumber) return
    await send({
      from: order.status,
      courierId: courier,
      trackingNumber,
      ...(needsEwayBill ? { ewayBillNumber: ewayBill } : {}),
    })
  }

  /** The same parcel again: the API finishes what began, whatever the key. */
  function finish() {
    if (!canPress || !request || pending) return
    if (key.current === '') key.current = crypto.randomUUID()
    void send({
      from: order.status,
      courierId: request.courierId,
      trackingNumber: request.trackingNumber,
      ...(request.ewayBillNumber ? { ewayBillNumber: request.ewayBillNumber } : {}),
    })
  }

  if (!allowed && !news && !mistake) return null

  return (
    <div className="space-y-2">
      {mistake && !asking && <FormAlert>{mistake}</FormAlert>}
      {allowed && request && (
        <>
          {began && <p className="rounded-md border border-warning px-4 py-3">{began}</p>}
          <Button aria-disabled={!canPress || undefined} pending={pending} onClick={finish}>
            Finish shipping
          </Button>
        </>
      )}
      {allowed && !request && choices.length > 0 && (
        <Button aria-disabled={!canPress || undefined} onClick={ask}>
          {words.button}
        </Button>
      )}
      {allowed && !request && choices.length === 0 && (
        <p>
          {words.none} <TextLink href="/admin/couriers/new">Add a courier</TextLink>
        </p>
      )}
      {/* Empty until the order is shipped, and then read out. It takes no room before. */}
      <p role="status" className="text-sm font-medium">
        {news}
      </p>
      {allowed && (request || choices.length > 0) && (
        <p className="hidden text-sm text-muted-foreground noscript:block">
          Shipping needs JavaScript.
        </p>
      )}
      <ConfirmDialog
        open={asking}
        title={words.title(order.number)}
        confirm={words.confirm}
        pending={pending}
        onConfirm={() => void confirm()}
        onClose={() => setAsking(false)}
      >
        <div className="space-y-4">
          <p>{words.what}</p>
          <div className="space-y-4 text-foreground">
            <Field label="Courier" error={missing.courier}>
              {(field) => (
                <Select
                  {...field}
                  value={courier}
                  disabled={pending}
                  onChange={(event) => {
                    setCourier(event.target.value)
                    setMissing((was) => ({ ...was, courier: undefined }))
                  }}
                >
                  <option value="">Choose the courier</option>
                  {choices.map(({ id, name }) => (
                    <option key={id} value={id}>
                      {name}
                    </option>
                  ))}
                </Select>
              )}
            </Field>
            <Field
              label="Tracking number"
              hint="As the courier's receipt shows it."
              error={missing.trackingNumber}
            >
              {(field) => (
                <Input
                  {...field}
                  value={trackingNumber}
                  maxLength={LONGEST_NUMBER}
                  autoComplete="off"
                  spellCheck={false}
                  disabled={pending}
                  onChange={(event) => {
                    setTrackingNumber(event.target.value)
                    if (event.target.value.trim() !== '')
                      setMissing((was) => ({ ...was, trackingNumber: undefined }))
                  }}
                />
              )}
            </Field>
            {needsEwayBill && consignment && (
              <Field
                label="E-way bill number"
                hint={`This parcel is worth ${formatPaise(consignment.valuePaise)} with GST, so it needs an e-way bill. Make it on the e-way bill portal first, then type its twelve digits.`}
                error={missing.ewayBillNumber}
              >
                {(field) => (
                  <Input
                    {...field}
                    value={ewayBill}
                    inputMode="numeric"
                    maxLength={LONGEST_EWAY_BILL}
                    autoComplete="off"
                    spellCheck={false}
                    disabled={pending}
                    onChange={(event) => {
                      setEwayBill(event.target.value)
                      if (event.target.value.trim() !== '')
                        setMissing((was) => ({ ...was, ewayBillNumber: undefined }))
                    }}
                  />
                )}
              </Field>
            )}
          </div>
          {mistake && asking && <FormAlert>{mistake}</FormAlert>}
        </div>
      </ConfirmDialog>
    </div>
  )
}

const nothingToWatch = () => () => {}
