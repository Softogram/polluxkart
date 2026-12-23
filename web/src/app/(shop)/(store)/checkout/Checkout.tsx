'use client'

import { LoaderCircle, MapPin, PackageCheck, ShoppingCart } from 'lucide-react'
import Link from 'next/link'
import { useEffect, useRef, useState, type ReactNode, type SyntheticEvent } from 'react'
import { ProductPicture } from '@/components/product/ProductPicture'
import { Failed } from '@/components/states/Failed'
import { Empty, Loading, Skeleton } from '@/components/states/States'
import { Button } from '@/components/ui/Button'
import { Field, FormAlert, Input, Radio } from '@/components/ui/Field'
import { TextLink } from '@/components/ui/TextLink'
import { linesOf, readablePhone, type Address } from '@/lib/address'
import { ApiError } from '@/lib/api/errors'
import { explain } from '@/lib/api/explain'
import { pageOfLine } from '@/lib/cart'
import { cashHint, cashRefusedNotes, type Cash } from '@/lib/cash-on-delivery'
import {
  askForQuote,
  ASKS_FOR_A_FRESH_QUOTE,
  attemptFor,
  checkoutWith,
  couponNote,
  deliveryNote,
  freeDeliveryNote,
  gstNote,
  lineNote,
  NEW_ADDRESS,
  PAYMENT_METHODS,
  placedNote,
  placeOrder,
  priceChangedNote,
  problemNotes,
  type Chosen,
  type PaymentMethod,
  type PlacedOrder,
  type Quote,
  type QuoteLine,
} from '@/lib/checkout'
import { formatPaise } from '@/lib/format'
import { itemsIn } from '@/lib/items'
import { askForCart, requestsSoFar, useKnownCart } from '@/lib/known-cart'
import { openAnew } from '@/lib/open-anew'
import { confirmationOf } from '@/lib/orders'
import { payPageOf } from '@/lib/payments'
import { Waiting } from './Waiting'

interface Props {
  addresses: Address[]
  /** What the address of the page asks for, or null without any address. */
  chosen: Chosen | null
}

/**
 * The checkout: where the order goes, how the shopper pays, and every amount of the order with what stops it, and the
 * button that places it. The browser first asks for the cart, which merges a cart of before sign-in, and then for the
 * quote, again after every choice and every change of the cart in the drawer.
 */
export function Checkout({ addresses, chosen: first }: Props) {
  const [chosen, setChosen] = useState(first)
  // The code as the shopper typed it. It stays out of the address of the page, so that no link carries it on.
  const [coupon, setCoupon] = useState<string | null>(null)
  const cart = useFreshCart()
  // An empty cart needs no quote.
  const quote = useQuote(chosen, cart.isEmpty ? null : cart.lines, coupon)
  const placing = usePlacing(chosen, quote)

  function choose(next: Chosen) {
    setChosen(next)
    placing.forget()
    // Without the router, so the server does not read the address book again for a choice.
    window.history.replaceState(null, '', checkoutWith(next))
  }

  function applyCoupon(code: string | null) {
    setCoupon(code)
    placing.forget()
  }

  // Before the cart, which the order emptied.
  if (placing.placed) return <Placed order={placing.placed} />
  if (cart.lines === null) {
    return cart.failure === null ? (
      <Waiting />
    ) : (
      <Failed reference={referenceOf(cart.failure)} onRetry={cart.retry}>
        {explain(cart.failure)}
      </Failed>
    )
  }
  if (cart.isEmpty || quote.answer?.problems.includes('EMPTY_CART')) {
    return (
      <Empty
        icon={ShoppingCart}
        title="Your cart is empty"
        next={{ href: '/', text: 'Go shopping' }}
      >
        What you add to your cart waits there until you order it.
      </Empty>
    )
  }
  const address = addresses.find(({ id }) => id === chosen?.address)
  if (chosen === null || address === undefined) {
    return (
      <Empty
        icon={MapPin}
        title="Where shall we deliver?"
        next={{ href: NEW_ADDRESS, text: 'Add an address' }}
      >
        Add the address where you want your order, and we work out what it costs to get it there.
      </Empty>
    )
  }

  return (
    <div className="grid items-start gap-6 lg:grid-cols-3">
      <div className="space-y-6 lg:col-span-2">
        <AddressChoice
          addresses={addresses}
          chosen={chosen.address}
          onChoose={(id) => choose({ ...chosen, address: id })}
        />
        <PaymentChoice
          chosen={chosen.pay}
          cash={quote.answer?.cash ?? null}
          onChoose={(pay) => choose({ ...chosen, pay })}
        />
        {quote.answer ? <Lines quote={quote.answer} /> : quote.failure === null && <LinesWaiting />}
      </div>
      <div className="space-y-6">
        <CouponField
          applied={coupon}
          answer={quote.answer}
          isWaiting={quote.isWaiting}
          onApply={applyCoupon}
          onRemove={() => applyCoupon(null)}
        />
        <section
          aria-labelledby="summary"
          aria-busy={quote.isWaiting || undefined}
          className="space-y-4 rounded-lg border border-border p-4"
        >
          <h2 id="summary" className="text-lg font-bold">
            What it costs
          </h2>
          {quote.failure !== null ? (
            <Failed reference={referenceOf(quote.failure)} onRetry={quote.retry}>
              {explain(quote.failure)}
            </Failed>
          ) : quote.answer ? (
            <>
              <Summary quote={quote.answer} address={address} isWaiting={quote.isWaiting} />
              <PlaceButton quote={quote.answer} isWaiting={quote.isWaiting} placing={placing} />
            </>
          ) : (
            <Loading what="Working out what your order costs">
              <Skeleton size="h-40 w-full" />
            </Loading>
          )}
        </section>
      </div>
    </div>
  )
}

const referenceOf = (error: unknown) => (error instanceof ApiError ? error.requestId : null)

/**
 * The cart, from a read that left after the page started: the cart of before sign-in has joined it then. The header
 * asks for it too, on every page that the browser loads, and the cart merges only once (#126). This asks also for a
 * page reached by a link, which the header does not see. Later, every press in the drawer brings a newer cart. What
 * the quote needs of it is its lines and their quantities, so two answers that say the same lead to one quote.
 */
function useFreshCart() {
  const [since] = useState(requestsSoFar)
  const known = useKnownCart()
  const [failure, setFailure] = useState<unknown>(null)
  useEffect(() => void askForCart().catch(setFailure), [])
  const fresh = known !== null && known.asked > since ? known.cart : null
  return {
    lines: fresh && fresh.lines.map(({ sku, quantity }) => `${sku} ${quantity}`).join(', '),
    isEmpty: fresh?.lines.length === 0,
    failure,
    retry: () => {
      setFailure(null)
      void askForCart().catch(setFailure)
    },
  }
}

/**
 * The quote for what is chosen, asked again after every choice, every other cart and every other coupon. An answer to
 * an older question is dropped. The last answer stays on the page while the next one is on its way.
 *
 * @param cart its lines and quantities, or null while there is nothing to quote
 * @param coupon the code that the shopper typed, or null for none
 */
function useQuote(chosen: Chosen | null, cart: string | null, coupon: string | null) {
  const [attempt, setAttempt] = useState(0)
  const question =
    chosen && cart !== null
      ? `${chosen.address} ${chosen.pay} ${cart} ${coupon ?? ''} ${attempt}`
      : null
  const [answer, setAnswer] = useState<{ to: string; quote?: Quote; failure?: unknown } | null>(
    null,
  )

  useEffect(() => {
    if (chosen === null || cart === null) return
    const asked = `${chosen.address} ${chosen.pay} ${cart} ${coupon ?? ''} ${attempt}`
    let isCurrent = true
    askForQuote(chosen.address, chosen.pay, coupon).then(
      (quote) => isCurrent && setAnswer({ to: asked, quote }),
      (failure: unknown) => isCurrent && setAnswer({ to: asked, failure }),
    )
    return () => {
      isCurrent = false
    }
  }, [chosen, cart, coupon, attempt])

  const isAnswered = answer !== null && answer.to === question
  return {
    answer: answer?.quote ?? null,
    failure: isAnswered && answer.failure !== undefined ? answer.failure : null,
    isWaiting: !isAnswered,
    retry: () => setAttempt((before) => before + 1),
  }
}

/** What the page says after a press on "Place order" that placed nothing. */
type Told =
  | { kind: 'nothing' }
  | { kind: 'price changed'; fromPaise: number }
  /** A refusal with a sentence of its own, after which the button is pressed again. */
  | { kind: 'refused'; error: unknown }
  /** Anything else, with its reference and "Try again". */
  | { kind: 'failed'; error: unknown }

/** The refusals that the page answers with their sentence beside the button. */
const SAID_BESIDE_THE_BUTTON = [
  'not_enough_stock',
  'order_not_ready',
  'order_being_placed',
  'coupon_refused',
  'cod_not_available',
]

/**
 * Places the order at the total that the quote shows, with the coupon that the quote checked. One key goes with each
 * attempt: the same again after a failure, so that an order that was placed but whose answer was lost is not placed
 * twice; a new one for another address, way to pay, total or coupon. After a refusal that makes what the page shows
 * old, it asks for a fresh quote.
 */
function usePlacing(chosen: Chosen | null, quote: ReturnType<typeof useQuote>) {
  const attempt = useRef<{ for: string; key: string } | null>(null)
  // A second press sends nothing while this is true.
  const [isSending, setSending] = useState(false)
  const [told, setTold] = useState<Told>({ kind: 'nothing' })
  const [placed, setPlaced] = useState<PlacedOrder | null>(null)

  async function place() {
    const shown = quote.answer
    if (isSending || chosen === null || shown === null || quote.isWaiting) return
    if (shown.problems.length > 0) return
    const coupon = shown.coupon?.code ?? null
    const asked = attemptFor(chosen, shown.totalPaise, coupon)
    if (attempt.current?.for !== asked) attempt.current = { for: asked, key: crypto.randomUUID() }
    setSending(true)
    setTold({ kind: 'nothing' })
    try {
      const order = await placeOrder(attempt.current.key, chosen, shown.totalPaise, coupon)
      setPlaced(order)
      // A new page, in place of the checkout in the history, so the back button does not lead to a checkout whose
      // cart is empty now. It asks for the cart in the header by itself. The thank-you stays while it loads. An
      // order paid online goes on to Razorpay's window, on the page that pays it (#138).
      void openAnew(nextPageOf(order))
    } catch (error) {
      const code = error instanceof ApiError ? error.code : null
      if (code === 'price_changed') setTold({ kind: 'price changed', fromPaise: shown.totalPaise })
      else if (code !== null && SAID_BESIDE_THE_BUTTON.includes(code))
        setTold({ kind: 'refused', error })
      else setTold({ kind: 'failed', error })
      if (code !== null && ASKS_FOR_A_FRESH_QUOTE.includes(code)) quote.retry()
    } finally {
      setSending(false)
    }
  }

  return { place, isSending, told, placed, forget: () => setTold({ kind: 'nothing' }) }
}

interface PlaceButtonProps {
  quote: Quote
  /** A newer quote is on its way. */
  isWaiting: boolean
  placing: ReturnType<typeof usePlacing>
}

/**
 * "Place order". While the quote is old, lists a problem, or an order is on its way, it says that it cannot be pressed
 * and keeps the keyboard where it is: a disabled button would drop it, and Tab would go on from the footer. A failure
 * takes its place until "Try again", and the keyboard goes with whichever button is there.
 */
function PlaceButton({ quote, isWaiting, placing }: PlaceButtonProps) {
  const { told } = placing
  const area = useRef<HTMLDivElement>(null)
  const wasPressed = useRef(false)
  useEffect(() => {
    // A button that had the focus went away, and the focus fell to the page.
    if (wasPressed.current && document.activeElement === document.body) {
      area.current?.querySelector('button')?.focus()
    }
  }, [told.kind])

  function press() {
    wasPressed.current = true
    return placing.place()
  }

  const isOff = placing.isSending || isWaiting || quote.problems.length > 0
  return (
    <div ref={area} className="space-y-3">
      {told.kind === 'failed' ? (
        <Failed reference={referenceOf(told.error)} onRetry={press}>
          {explain(told.error)}
        </Failed>
      ) : (
        <>
          {told.kind === 'price changed' && !isWaiting && (
            <FormAlert>{priceChangedNote(told.fromPaise, quote.totalPaise)}</FormAlert>
          )}
          {told.kind === 'refused' && <FormAlert>{explain(told.error)}</FormAlert>}
          <Button
            size="large"
            aria-disabled={isOff || undefined}
            aria-busy={placing.isSending || undefined}
            onClick={() => void press()}
          >
            {placing.isSending && <LoaderCircle aria-hidden className="animate-spin" />}
            Place order
          </Button>
        </>
      )}
    </div>
  )
}

interface CouponFieldProps {
  /** The code that the shopper applied, as they typed it, or null for none. */
  applied: string | null
  /** The last quote that came. */
  answer: Quote | null
  /** A newer quote is on its way, which may be for another code. */
  isWaiting: boolean
  onApply: (code: string) => void
  onRemove: () => void
}

/**
 * Where the shopper types a coupon code. The page knows no codes: it sends what was typed with the quote, and says what
 * the API answered, the discount or why the code does not work. Only one coupon goes with an order.
 */
function CouponField({ applied, answer, isWaiting, onApply, onRemove }: CouponFieldProps) {
  const [typed, setTyped] = useState('')
  const [isEmpty, setEmpty] = useState(false)
  const said = applied !== null && !isWaiting ? (answer?.coupon ?? null) : null

  function apply(event: SyntheticEvent<HTMLFormElement>) {
    event.preventDefault()
    const code = typed.trim()
    setEmpty(code === '')
    if (code !== '') onApply(code)
  }

  return (
    <section aria-labelledby="coupon" className="space-y-3 rounded-lg border border-border p-4">
      <h2 id="coupon" className="text-lg font-bold">
        Coupon
      </h2>
      {applied === null ? (
        <form method="post" noValidate onSubmit={apply} className="flex items-end gap-2">
          <div className="grow">
            <Field label="Coupon code" error={isEmpty ? 'Please type the code first.' : undefined}>
              {(field) => (
                <Input
                  {...field}
                  name="couponCode"
                  value={typed}
                  onChange={(event) => setTyped(event.target.value)}
                  maxLength={40}
                  autoComplete="off"
                  autoCapitalize="characters"
                  spellCheck={false}
                />
              )}
            </Field>
          </div>
          <Button kind="outline" type="submit">
            Apply
          </Button>
        </form>
      ) : (
        <div className="space-y-2">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <p className="font-medium break-all">{said?.code ?? applied}</p>
            <Button
              kind="outline"
              onClick={() => {
                setTyped('')
                onRemove()
              }}
            >
              Remove
            </Button>
          </div>
          <p
            role="status"
            className={`text-sm ${said && said.outcome !== 'APPLIES' ? 'font-medium text-destructive' : ''}`}
          >
            {said && answer
              ? couponNote(said, answer.discountPaise)
              : isWaiting && 'Checking the coupon.'}
          </p>
        </div>
      )}
    </section>
  )
}

/**
 * The order is placed: its number, what it costs, and what happens next. It stays while the order's page loads, and
 * leads there too, so a shopper whose connection fails at that moment still knows that the order is placed.
 */
/** The page after "Place order": the one that pays an order online, or the confirmation of a cash order. */
const nextPageOf = (order: PlacedOrder) =>
  order.paymentMethod === 'ONLINE' ? payPageOf(order.number) : confirmationOf(order.number)

function Placed({ order }: { order: PlacedOrder }) {
  return (
    <div role="status">
      <Empty
        icon={PackageCheck}
        title="Thank you, your order is placed"
        next={{
          href: nextPageOf(order),
          text: order.paymentMethod === 'ONLINE' ? 'Pay now' : 'See your order',
        }}
        takesFocus
      >
        Your order number is {order.number}, and it costs {formatPaise(order.totalPaise)}.{' '}
        {placedNote(order)}
      </Empty>
    </div>
  )
}

interface AddressChoiceProps {
  addresses: Address[]
  chosen: string
  onChoose: (id: string) => void
}

/** The saved addresses, the default one first, and the way to add one, which leads back here. */
function AddressChoice({ addresses, chosen, onChoose }: AddressChoiceProps) {
  return (
    <fieldset className="space-y-2 rounded-lg border border-border p-4">
      <legend className="px-1 text-lg font-bold">Deliver to</legend>
      {addresses.map((address) => (
        <Radio
          key={address.id}
          name="address"
          value={address.id}
          checked={address.id === chosen}
          onChange={() => onChoose(address.id)}
          label={
            <span className="block py-2">
              <span className="block font-medium">{address.name}</span>
              <span className="block text-muted-foreground">
                {linesOf(address).join(', ')}. Phone {readablePhone(address.phone)}.
              </span>
            </span>
          }
        />
      ))}
      <TextLink href={NEW_ADDRESS} standsAlone>
        Add a new address
      </TextLink>
    </fieldset>
  )
}

interface PaymentChoiceProps {
  chosen: PaymentMethod
  /** What the last quote told about cash, or null before the first one. */
  cash: Cash | null
  onChoose: (pay: PaymentMethod) => void
}

/**
 * Cash on Delivery stands where this order may be paid in cash, and while it is chosen, so that a choice never
 * vanishes unseen: "Before you can order" says then why it cannot be. Where the area offers cash but a limit stops
 * this order, its sentence stands in place of the choice instead. A choice that cannot be chosen is never shown
 * switched off, because a switched-off control drops the keyboard.
 */
function PaymentChoice({ chosen, cash, onChoose }: PaymentChoiceProps) {
  const isCashChosen = chosen === 'CASH_ON_DELIVERY'
  const offersCash = isCashChosen || cash?.refusals.length === 0
  const methods: PaymentMethod[] = offersCash ? ['ONLINE', 'CASH_ON_DELIVERY'] : ['ONLINE']
  const refused = cash !== null && !isCashChosen ? cashRefusedNotes(cash) : []
  const hintOf = (method: PaymentMethod) =>
    method === 'CASH_ON_DELIVERY' ? cashHint(cash?.feePaise ?? 0) : PAYMENT_METHODS[method].hint
  return (
    <fieldset className="space-y-2 rounded-lg border border-border p-4">
      <legend className="px-1 text-lg font-bold">How you pay</legend>
      {methods.map((method) => (
        <Radio
          key={method}
          name="pay"
          value={method}
          checked={method === chosen}
          onChange={() => onChoose(method)}
          label={
            <span className="block py-2">
              <span className="block font-medium">{PAYMENT_METHODS[method].name}</span>
              <span className="block text-muted-foreground">{hintOf(method)}</span>
            </span>
          }
        />
      ))}
      {refused.map((note) => (
        <p key={note} className="text-sm">
          {note}
        </p>
      ))}
    </fieldset>
  )
}

/** What is in the order, as the quote has it, each line with what stops it. */
function Lines({ quote }: { quote: Quote }) {
  return (
    <section aria-labelledby="lines" className="rounded-lg border border-border">
      <div className="flex flex-wrap items-center justify-between gap-2 p-4 pb-0">
        <h2 id="lines" className="text-lg font-bold">
          What you order
        </h2>
        <TextLink href="/cart" standsAlone>
          Change your cart
        </TextLink>
      </div>
      <ul className="divide-y divide-border">
        {quote.lines.map((line) => (
          <Line key={line.sku} line={line} />
        ))}
      </ul>
    </section>
  )
}

function Line({ line }: { line: QuoteLine }) {
  const note = lineNote(line)
  return (
    <li className="flex gap-3 p-4">
      {line.picture ? (
        <ProductPicture
          files={line.picture.files}
          alt=""
          sizes="64px"
          className="size-16 shrink-0 rounded-md border border-border"
        />
      ) : (
        <div className="size-16 shrink-0 rounded-md border border-border" />
      )}
      <div className="min-w-0 grow space-y-1">
        <p className="text-xs tracking-wide text-muted-foreground uppercase">{line.brand}</p>
        <Link
          href={pageOfLine(line)}
          prefetch={false}
          className="font-medium break-words underline-offset-4 hover:underline"
        >
          {line.name}
          {line.choices && <span className="text-muted-foreground">, {line.choices}</span>}
        </Link>
        <div className="flex flex-wrap items-baseline justify-between gap-2 text-sm">
          <p>
            Quantity {line.quantity}
            {line.unitPricePaise != null && (
              <span className="text-muted-foreground">
                {' '}
                at {formatPaise(line.unitPricePaise)} each
              </span>
            )}
          </p>
          {line.amountPaise != null && (
            <p className="font-heading font-bold">{formatPaise(line.amountPaise)}</p>
          )}
        </div>
        {note && <p className="text-sm font-medium text-destructive">{note}</p>}
      </div>
    </li>
  )
}

function LinesWaiting() {
  return (
    <Loading what="Loading what is in your order">
      <Skeleton size="h-40 w-full" />
    </Loading>
  )
}

interface SummaryProps {
  quote: Quote
  address: Address
  /** A newer quote is on its way. */
  isWaiting: boolean
}

/**
 * Every amount of the order, as the API worked it out: the goods, the discount, delivery, the fee for cash when cash
 * is chosen, and the total, with the GST that the total holds. Then what stops the order, each with the way to put it
 * right.
 */
function Summary({ quote, address, isWaiting }: SummaryProps) {
  const notes = problemNotes(quote, address)
  const delivery = deliveryNote(quote.delivery)
  return (
    <>
      <dl className="space-y-2 text-sm">
        <Row term={itemsIn(quote.units)}>{formatPaise(quote.goodsPaise)}</Row>
        {quote.discountPaise > 0 && <Row term="Discount">-{formatPaise(quote.discountPaise)}</Row>}
        <Row term="Delivery" note={freeDeliveryNote(quote.delivery)}>
          {quote.delivery.feePaise === 0 ? 'Free' : formatPaise(quote.delivery.feePaise)}
        </Row>
        {quote.paymentMethod === 'CASH_ON_DELIVERY' && quote.cash.feePaise > 0 && (
          <Row term="Cash on Delivery fee">{formatPaise(quote.cash.feePaise)}</Row>
        )}
        <div className="flex items-baseline justify-between gap-2 border-t border-border pt-2">
          <dt className="text-base font-bold">Total</dt>
          <dd className="font-heading text-xl font-bold">{formatPaise(quote.totalPaise)}</dd>
        </div>
      </dl>
      <p className="text-sm text-muted-foreground">{gstNote(quote)}</p>
      {delivery && <p className="text-sm">{delivery}</p>}
      {quote.paymentMethod === 'CASH_ON_DELIVERY' && quote.problems.length === 0 && (
        <p className="text-sm">
          You pay {formatPaise(quote.totalPaise)} in cash when the parcel comes.
        </p>
      )}
      <p role="status" className="sr-only">
        {isWaiting
          ? 'Working out what your order costs.'
          : `Total ${formatPaise(quote.totalPaise)}.`}
      </p>
      {notes.length > 0 && (
        <div className="space-y-3 rounded-md border border-destructive p-3">
          <h3 className="text-sm font-bold">Before you can order</h3>
          <ul className="space-y-3 text-sm">
            {notes.map((note) => (
              <li key={note.text} className="space-y-1">
                <p>{note.text}</p>
                {note.fix && (
                  <TextLink href={note.fix.href} standsAlone>
                    {note.fix.text}
                  </TextLink>
                )}
              </li>
            ))}
          </ul>
        </div>
      )}
    </>
  )
}

/** A line of the sums, with a sentence under it where it needs one. */
function Row({
  term,
  note,
  children,
}: {
  term: string
  note?: string | null
  children: ReactNode
}) {
  return (
    <div className="flex flex-wrap items-baseline justify-between gap-x-2">
      <dt>{term}</dt>
      <dd className="font-medium">{children}</dd>
      {note && <dd className="w-full text-muted-foreground">{note}</dd>}
    </div>
  )
}
