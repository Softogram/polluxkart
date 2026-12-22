'use client'

import { Minus, Plus, ShoppingCart } from 'lucide-react'
import Link from 'next/link'
import { useRef, useState } from 'react'
import { ProductPicture } from '@/components/product/ProductPicture'
import { Empty } from '@/components/states/States'
import { Button } from '@/components/ui/Button'
import { explain } from '@/lib/api/explain'
import {
  changedNote,
  changeQuantity,
  itemsIn,
  leftOutNote,
  mergeNote,
  MOST_OF_ONE,
  newNotices,
  pageOfLine,
  priceNote,
  removeFromCart,
  seePrice,
  stockNote,
  uncheckedNote,
  type Cart,
  type CartLine,
} from '@/lib/cart'
import { formatPaise } from '@/lib/format'

/**
 * The lines of the cart, and what they cost together. Each press sends one change, and the page shows the cart of
 * the answer: every amount comes from the server, which works it out from today's prices. A line says when its price
 * changed since the shopper chose it, and when it cannot be ordered as it is, so nothing waits for them at checkout.
 */
export function CartLines({ cart: first }: { cart: Cart }) {
  const [cart, setCart] = useState(first)
  // While a change is on its way, the cart takes no second one.
  const [busy, setBusy] = useState<string | null>(null)
  const working = useRef(false)
  const [mistake, setMistake] = useState<{ sku: string; text: string } | null>(null)
  const [news, setNews] = useState('')
  const heading = useRef<HTMLHeadingElement>(null)

  /**
   * @param done what the press did, for a screen reader, which then also hears every notice that the answer brings
   * @param then where the keyboard goes on, when the button that was pressed is gone
   */
  async function change(
    line: CartLine,
    work: () => Promise<Cart>,
    done: string,
    then?: () => void,
  ) {
    if (working.current) return
    working.current = true
    setBusy(line.sku)
    setMistake(null)
    setNews('')
    try {
      const next = await work()
      setCart(next)
      setNews([done, ...newNotices(cart, next)].join(' '))
      then?.()
    } catch (error) {
      setMistake({ sku: line.sku, text: explain(error) })
    } finally {
      working.current = false
      setBusy(null)
    }
  }

  if (cart.lines.length === 0) {
    return (
      <>
        <Empty
          icon={ShoppingCart}
          title="Your cart is empty"
          next={{ href: '/', text: 'Go shopping' }}
          isPage
        >
          What you add to your cart waits here until you order it.
        </Empty>
        <p role="status" className="sr-only">
          {news}
        </p>
      </>
    )
  }

  return (
    <div className="grid items-start gap-6 lg:grid-cols-3">
      <h1 ref={heading} tabIndex={-1} className="text-2xl font-bold outline-none lg:col-span-3">
        Your cart
      </h1>
      <Notes cart={cart} />
      <ul className="divide-y divide-border rounded-lg border border-border lg:col-span-2">
        {cart.lines.map((line) => (
          <li key={line.sku} className="flex gap-3 p-3 sm:gap-4 sm:p-4">
            <Picture line={line} />
            <div className="min-w-0 grow space-y-2">
              <Name line={line} />
              {line.onSale ? (
                <p
                  id={priceOf(line)}
                  tabIndex={-1}
                  className="text-sm text-muted-foreground outline-none"
                >
                  {formatPaise(line.pricePaise!)} each
                </p>
              ) : (
                <p className="text-sm font-medium text-destructive">No longer sold</p>
              )}
              <PriceNote
                line={line}
                isBusy={busy !== null}
                onSee={() =>
                  void change(
                    line,
                    () => seePrice(line.sku, line.pricePaise!),
                    `${line.name} stays in your cart at ${formatPaise(line.pricePaise!)} each.`,
                    // The button is gone, and the price says what the shopper agreed to.
                    () => document.getElementById(priceOf(line))?.focus(),
                  )
                }
              />
              <StockNote line={line} />
              <MergeNote line={line} />
              <div className="flex flex-wrap items-center justify-between gap-2">
                {line.onSale ? (
                  <Stepper
                    line={line}
                    isBusy={busy !== null}
                    onChange={(quantity) =>
                      void change(
                        line,
                        () => changeQuantity(line.sku, quantity),
                        `${line.name}: ${quantity} in your cart.`,
                      )
                    }
                  />
                ) : (
                  <p className="text-sm">Quantity {line.quantity}</p>
                )}
                {line.amountPaise != null && (
                  <p className="font-heading font-bold">{formatPaise(line.amountPaise)}</p>
                )}
              </div>
              <Button
                kind="ghost"
                aria-disabled={busy !== null || undefined}
                onClick={() =>
                  void change(
                    line,
                    () => removeFromCart(line.sku),
                    `${line.name} is out of your cart.`,
                    // Its buttons are gone, and the keyboard goes on from the top of the cart.
                    () => heading.current?.focus(),
                  )
                }
              >
                Remove <span className="sr-only">{line.name}</span>
              </Button>
              {mistake?.sku === line.sku && (
                <p role="alert" className="text-sm text-destructive">
                  {mistake.text}
                </p>
              )}
            </div>
          </li>
        ))}
      </ul>
      <section aria-label="Summary" className="space-y-2 rounded-lg border border-border p-4">
        <div className="flex items-baseline justify-between gap-2">
          <h2 className="font-medium">Subtotal ({itemsIn(cart.units)})</h2>
          <p className="font-heading text-xl font-bold">{formatPaise(cart.subtotalPaise)}</p>
        </div>
        <p className="text-sm text-muted-foreground">Inclusive of all taxes.</p>
        <p className="text-sm text-muted-foreground">Delivery is worked out at checkout.</p>
      </section>
      <p role="status" className="sr-only">
        {news}
      </p>
    </div>
  )
}

function Picture({ line }: { line: CartLine }) {
  return line.picture ? (
    <ProductPicture
      files={line.picture.files}
      alt=""
      sizes="96px"
      className="size-20 shrink-0 rounded-md border border-border sm:size-24"
    />
  ) : (
    <div className="size-20 shrink-0 rounded-md border border-border sm:size-24" />
  )
}

/** The place of a line's price, where the keyboard goes on after "OK". */
const priceOf = (line: CartLine) => `price-${line.sku}`

/**
 * Above the lines: how many versions did not fit when the cart from before sign-in joined, how many lines changed
 * since the shopper chose them, and that nobody could check the stock. Nothing when all is well.
 */
function Notes({ cart }: { cart: Cart }) {
  const notes = [leftOutNote(cart.leftOut), changedNote(cart), uncheckedNote(cart)].filter(
    (note) => note != null,
  )
  return (
    notes.length > 0 && (
      <div className="space-y-1 lg:col-span-3">
        {notes.map((note) => (
          <p key={note} className="text-sm">
            {note}
          </p>
        ))}
      </div>
    )
  )
}

interface PriceNoteProps {
  line: CartLine
  /** Another change is on its way. */
  isBusy: boolean
  onSee: () => void
}

/**
 * When today's price is another than the one that the shopper chose the line at: both prices, and "OK", which keeps
 * the line at today's. It stays until then, also when the shopper comes back days later.
 */
function PriceNote({ line, isBusy, onSee }: PriceNoteProps) {
  const note = priceNote(line)
  return (
    note && (
      <div className="flex flex-wrap items-center gap-2">
        <p className="text-sm font-medium">{note}</p>
        {/* A name of its own, because a browser reads a hidden part of the text as a word apart: "OK , keep". */}
        <Button
          kind="outline"
          aria-label={`OK, keep ${line.name} at the new price`}
          aria-disabled={isBusy || undefined}
          onClick={onSee}
        >
          OK
        </Button>
      </div>
    )
  )
}

/** When the line cannot be ordered as it is. It never says how many units there are. */
function StockNote({ line }: { line: CartLine }) {
  const note = stockNote(line)
  return note && <p className="text-sm font-medium">{note}</p>
}

/** What joining the cart from before sign-in did to this line, until the shopper changes it. */
function MergeNote({ line }: { line: CartLine }) {
  const note = mergeNote(line)
  return note && <p className="text-sm text-muted-foreground">{note}</p>
}

/** The name says the version too, and leads to its page. */
function Name({ line }: { line: CartLine }) {
  return (
    <div>
      <p className="text-xs tracking-wide text-muted-foreground uppercase">{line.brand}</p>
      <Link
        href={pageOfLine(line)}
        prefetch={false}
        className="font-medium break-words underline-offset-4 hover:underline"
      >
        {line.name}
        {line.choices && <span className="text-muted-foreground">, {line.choices}</span>}
      </Link>
    </div>
  )
}

interface StepperProps {
  line: CartLine
  /** Another change is on its way. */
  isBusy: boolean
  onChange: (quantity: number) => void
}

/**
 * One fewer and one more, at least one and at most ten. "Remove" takes the last one out. A button that cannot be
 * pressed says so, and keeps the keyboard where it is: a disabled one would drop it.
 */
function Stepper({ line: { name, quantity }, isBusy, onChange }: StepperProps) {
  const step = (by: number, isPossible: boolean) => ({
    'aria-disabled': isBusy || !isPossible || undefined,
    onClick: () => isPossible && onChange(quantity + by),
  })
  return (
    <div role="group" aria-label={`Quantity of ${name}`} className="flex items-center gap-1">
      <Button
        kind="outline"
        size="icon"
        aria-label={`One fewer ${name}`}
        {...step(-1, quantity > 1)}
      >
        <Minus aria-hidden />
      </Button>
      <span className="min-w-8 text-center font-medium tabular-nums">{quantity}</span>
      <Button
        kind="outline"
        size="icon"
        aria-label={`One more ${name}`}
        {...step(1, quantity < MOST_OF_ONE)}
      >
        <Plus aria-hidden />
      </Button>
    </div>
  )
}
