// What Razorpay keeps about one account, and its rules, held in memory.
// Shapes, field names and statuses follow Razorpay's documentation (README.md, "Sources").
// The descriptions of errors are our own words: code may read error codes and reasons, never descriptions.

import { createHmac, randomBytes } from 'node:crypto'

const LETTERS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'

/** An id as Razorpay writes them: a prefix, a line and 14 letters or digits, such as `pay_29QQoUBi66xm2f`. */
export function newId(prefix) {
  let id = prefix + '_'
  for (const byte of randomBytes(14)) id += LETTERS[byte % LETTERS.length]
  return id
}

/** HMAC-SHA256 as a hexadecimal text: how Razorpay signs a checkout result and a webhook. */
export const sign = (secret, text) => createHmac('sha256', secret).update(text).digest('hex')

/**
 * JSON as Razorpay's servers write it, written by PHP: no spaces, and "/" and every character
 * outside ASCII escaped. So a program that reads a webhook and writes it again gets other bytes.
 */
export function json(value) {
  return JSON.stringify(value)
    .replace(/\//g, '\\/')
    .replace(/[\u007f-\uffff]/g, (c) => '\\u' + c.charCodeAt(0).toString(16).padStart(4, '0'))
}

/** An answer of Razorpay that refuses a request, with its status and its documented body. */
export class Refusal extends Error {
  constructor(status, description, more = {}) {
    super(description)
    const { code = 'BAD_REQUEST_ERROR', source = 'business', step = 'payment_initiation' } = more
    const { reason = 'input_validation_failed', field } = more
    this.status = status
    const error = { code, description, source, step, reason, metadata: {} }
    this.body = { error: field ? { ...error, field } : error }
  }
}

/** For what is not about one payment, such as a wrong key or a failing server. */
export const notAbout = { source: 'NA', step: 'NA', reason: 'NA' }

export const METHODS = ['upi', 'card', 'netbanking', 'wallet']
export const OUTCOMES = ['captured', 'authorized', 'failed', 'pending']

/** Why a payment failed: what Razorpay puts into the payment and into Checkout's `payment.failed`. */
export const FAILURES = {
  declined: {
    description: 'Your bank declined this payment.',
    source: 'bank',
    step: 'payment_authorization',
    reason: 'payment_failed',
  },
  insufficient_funds: {
    description: 'There is not enough money in the account.',
    source: 'customer',
    step: 'payment_authorization',
    reason: 'insufficient_funds',
  },
  cancelled: {
    description: 'The shopper cancelled the payment.',
    source: 'customer',
    step: 'payment_authentication',
    reason: 'payment_cancelled',
  },
  timed_out: {
    description: 'The shopper did not approve the payment in time.',
    source: 'customer',
    step: 'payment_authentication',
    reason: 'payment_timed_out',
  },
}

const digits = (howMany) => [...randomBytes(howMany)].map((byte) => byte % 10).join('')

/** What each way to pay adds to a payment. */
function paidWith(method) {
  const none = { card_id: null, bank: null, wallet: null, vpa: null }
  switch (method) {
    case 'card':
      return { ...none, card_id: newId('card'), acquirer_data: { auth_code: digits(6) } }
    case 'netbanking':
      return { ...none, bank: 'HDFC', acquirer_data: { bank_transaction_id: digits(7) } }
    case 'wallet':
      return { ...none, wallet: 'mobikwik', acquirer_data: { transaction_id: null } }
    default:
      return { ...none, vpa: 'shopper@standin', acquirer_data: { rrn: digits(12) } }
  }
}

/** Razorpay writes notes without any as an empty list, and others as an object. */
const notesOf = (notes) => (notes && Object.keys(notes).length > 0 ? { ...notes } : [])

const isWhole = (value) => Number.isSafeInteger(value)

/** Refuses every field that this request does not know, as Razorpay does. */
function onlyThese(body, known) {
  for (const key of Object.keys(body)) {
    if (!known.includes(key)) throw new Refusal(400, `${key} is/are not required and should not be sent`, { field: key })
  }
}

function checkNotes(notes) {
  if (notes === undefined) return
  const fine =
    notes !== null &&
    typeof notes === 'object' &&
    Object.keys(notes).length <= 15 &&
    Object.values(notes).every((value) => typeof value === 'string' && value.length <= 256)
  if (!fine) throw new Refusal(400, 'notes can have at most 15 texts of at most 256 characters', { field: 'notes' })
}

export class Book {
  constructor({ accountId, keySecret, webhookSecret, webhooks, now = () => Math.floor(Date.now() / 1000) }) {
    this.accountId = accountId
    this.keySecret = keySecret
    this.webhookSecret = webhookSecret
    this.webhooks = webhooks
    this.now = now
    this.orders = new Map()
    this.payments = new Map()
    this.refunds = new Map()
    this.idempotency = new Map()
    this.events = []
    this.listeners = []
  }

  /** Called with every new event, in the order they happen. */
  onEvent(listener) {
    this.listeners.push(listener)
  }

  // ------------------------------------------------------------------ Razorpay's API

  createOrder(body) {
    onlyThese(body, ['amount', 'currency', 'receipt', 'notes', 'partial_payment', 'first_payment_min_amount'])
    const { amount, currency, receipt, notes } = body
    if (amount === undefined) throw new Refusal(400, 'The amount field is required.', { field: 'amount' })
    if (!isWhole(amount)) throw new Refusal(400, 'The amount must be an integer.', { field: 'amount' })
    if (amount < 100) throw new Refusal(400, 'The amount must be atleast INR 1.00', { field: 'amount' })
    if (currency === undefined) throw new Refusal(400, 'The currency field is required.', { field: 'currency' })
    // The shop sells in rupees only, like an account without international payments.
    if (currency !== 'INR') throw new Refusal(400, 'Currency is not supported', { field: 'currency' })
    if (receipt !== undefined && (typeof receipt !== 'string' || receipt.length > 40)) {
      throw new Refusal(400, 'The receipt may not be greater than 40 characters.', { field: 'receipt' })
    }
    checkNotes(notes)
    const order = {
      id: newId('order'),
      amount,
      amount_paid: 0,
      currency,
      receipt: receipt ?? null,
      status: 'created',
      attempts: 0,
      notes: notes ?? {},
      created_at: this.now(),
      webhooks: this.webhooks,
    }
    this.orders.set(order.id, order)
    return orderView(order)
  }

  order(id) {
    return orderView(this.#order(id))
  }

  /** The orders with this receipt, the newest first, as Razorpay's list of orders filters them. */
  ordersWithReceipt(receipt) {
    if (typeof receipt !== 'string' || !receipt) {
      throw new Refusal(400, 'The stand-in lists orders of one receipt only.', { field: 'receipt' })
    }
    const found = [...this.orders.values()].filter((order) => order.receipt === receipt).reverse()
    return collection(found.map(orderView))
  }

  paymentsOf(orderId) {
    const order = this.#order(orderId)
    return collection([...this.payments.values()].filter((payment) => payment.order_id === order.id).map(paymentView))
  }

  payment(id) {
    return paymentView(this.#payment(id))
  }

  capture(id, body) {
    onlyThese(body, ['amount', 'currency'])
    const payment = this.#payment(id)
    const { amount, currency } = body
    if (!isWhole(amount)) throw new Refusal(400, 'The amount field is required.', { field: 'amount' })
    if (currency === undefined) throw new Refusal(400, 'The currency field is required.', { field: 'currency' })
    if (payment.status === 'captured' || payment.status === 'refunded') {
      throw new Refusal(400, 'This payment has already been captured')
    }
    if (payment.status !== 'authorized') {
      throw new Refusal(400, 'Only payments which have been authorized and not yet captured can be captured')
    }
    if (amount !== payment.amount || currency !== payment.currency) {
      throw new Refusal(400, 'Capture amount must be equal to the amount authorized', { field: 'amount' })
    }
    this.#capture(payment)
    return paymentView(payment)
  }

  refund(paymentId, body, key) {
    if (key !== undefined) {
      if (!/^[A-Za-z0-9_-]{10,}$/.test(key)) {
        throw new Refusal(400, 'X-Refund-Idempotency must be at least 10 letters, digits, - or _')
      }
      const seen = this.idempotency.get(key)
      const asked = JSON.stringify([paymentId, body])
      if (seen && seen.asked === asked) return refundView(this.refunds.get(seen.refund))
      if (seen) throw new Refusal(409, 'This X-Refund-Idempotency was sent before with another request')
    }
    onlyThese(body, ['amount', 'speed', 'notes', 'receipt'])
    const payment = this.#payment(paymentId)
    // Razorpay keeps a refund's receipt as a second idempotency key: a second refund of the payment with it is refused.
    if (body.receipt !== undefined && this.#refundsOf(payment.id).some((refund) => refund.receipt === body.receipt)) {
      throw new Refusal(400, 'A refund of this payment has this receipt already', { field: 'receipt' })
    }
    if (payment.status === 'refunded') throw new Refusal(400, 'The payment has been fully refunded already')
    if (payment.status !== 'captured') throw new Refusal(400, 'Only a captured payment can be refunded')
    const left = payment.amount - payment.amount_refunded
    const amount = body.amount ?? left
    if (!isWhole(amount) || amount < 100) {
      throw new Refusal(400, 'The refund amount must be at least INR 1.00', { field: 'amount' })
    }
    if (amount > left) {
      throw new Refusal(400, 'The total refund amount is greater than the refund payment amount', { field: 'amount' })
    }
    const speed = body.speed ?? 'normal'
    if (speed !== 'normal' && speed !== 'optimum') {
      throw new Refusal(400, 'The selected speed is invalid.', { field: 'speed' })
    }
    checkNotes(body.notes)
    const refund = {
      id: newId('rfnd'),
      amount,
      currency: payment.currency,
      payment_id: payment.id,
      notes: body.notes ?? {},
      receipt: body.receipt ?? null,
      created_at: this.now(),
      status: payment.refund_outcome,
      speed_processed: speed === 'optimum' ? 'instant' : 'normal',
      speed_requested: speed,
      idempotency_key: key ?? null,
    }
    this.refunds.set(refund.id, refund)
    if (key !== undefined) this.idempotency.set(key, { asked: JSON.stringify([paymentId, body]), refund: refund.id })
    payment.amount_refunded += amount
    if (payment.amount_refunded === payment.amount) payment.status = 'refunded'
    this.#emit('refund.created', payment, refund)
    if (refund.status === 'processed') this.#emit('refund.processed', payment, refund)
    return refundView(refund)
  }

  refundsOf(paymentId) {
    const payment = this.#payment(paymentId)
    return collection(this.#refundsOf(payment.id).map(refundView))
  }

  refundById(id) {
    const refund = this.refunds.get(id)
    if (!refund) throw doesNotExist()
    return refundView(refund)
  }

  // ------------------------------------------------------------------ what a test or the window does

  /** A shopper pays for an order in Razorpay's window, and this is what happens. */
  pay(orderId, choice) {
    const order = this.#order(orderId)
    const { outcome = 'captured', method = 'upi', reason = 'declined', signature = 'right' } = choice
    if (!OUTCOMES.includes(outcome)) throw new Refusal(400, `outcome is one of ${OUTCOMES.join(', ')}`)
    if (!METHODS.includes(method)) throw new Refusal(400, `method is one of ${METHODS.join(', ')}`)
    if (!(reason in FAILURES)) throw new Refusal(400, `reason is one of ${Object.keys(FAILURES).join(', ')}`)
    if (order.status === 'paid') throw new Refusal(400, 'This order has already been paid')
    const amount = choice.amount ?? order.amount
    const currency = choice.currency ?? order.currency
    if (!isWhole(amount) || amount < 1) throw new Refusal(400, 'amount is a whole number of paise')
    if (typeof currency !== 'string' || !/^[A-Z]{3}$/.test(currency)) throw new Refusal(400, 'currency has 3 letters')

    const payment = {
      id: newId('pay'),
      amount,
      currency,
      status: 'created',
      order_id: order.id,
      method,
      amount_refunded: 0,
      captured: false,
      description: choice.description ?? null,
      ...paidWith(method),
      email: choice.email ?? 'shopper@example.com',
      contact: choice.contact ?? '+919000000000',
      notes: {},
      fee: null,
      tax: null,
      failure: null,
      created_at: this.now(),
      refund_outcome: 'processed',
    }
    this.payments.set(payment.id, payment)
    order.attempts += 1
    order.status = 'attempted'
    if (outcome !== 'pending') this.#move(payment, outcome, reason)

    const secret = signature === 'wrong' ? 'not-the-key-secret' : this.keySecret
    return {
      payment: paymentView(payment),
      checkout:
        payment.status === 'authorized' || payment.status === 'captured'
          ? {
              razorpay_payment_id: payment.id,
              razorpay_order_id: order.id,
              razorpay_signature: sign(secret, order.id + '|' + payment.id),
            }
          : null,
      error: payment.status === 'failed' ? checkoutError(payment) : null,
    }
  }

  /**
   * A payment that waited moves on later: the shopper approves it, the bank answers late, it runs out, or Razorpay
   * gives back an authorized payment that nobody captured in time (`refunded`).
   */
  settle(paymentId, { outcome, reason = 'timed_out' }) {
    const payment = this.#payment(paymentId)
    if (!(reason in FAILURES)) throw new Refusal(400, `reason is one of ${Object.keys(FAILURES).join(', ')}`)
    this.#move(payment, outcome, reason)
    return paymentView(payment)
  }

  /** How the next refunds of this payment begin: `processed` at once, or `pending` until settled. */
  refundsBegin(paymentId, status) {
    if (status !== 'processed' && status !== 'pending') throw new Refusal(400, 'status is processed or pending')
    this.#payment(paymentId).refund_outcome = status
  }

  settleRefund(refundId, status) {
    const refund = this.refunds.get(refundId)
    if (!refund) throw doesNotExist()
    if (refund.status !== 'pending') throw new Refusal(400, `The refund is ${refund.status} already`)
    if (status !== 'processed' && status !== 'failed') throw new Refusal(400, 'status is processed or failed')
    const payment = this.payments.get(refund.payment_id)
    refund.status = status
    if (status === 'failed') {
      payment.amount_refunded -= refund.amount
      if (payment.status === 'refunded') payment.status = 'captured'
    }
    this.#emit('refund.' + status, payment, refund)
    return refundView(refund)
  }

  /** Whether the events of this order are sent at once (`auto`) or only when a test says (`held`). */
  sendEventsOf(orderId, webhooks) {
    if (webhooks !== 'auto' && webhooks !== 'held') throw new Refusal(400, 'webhooks is auto or held')
    this.#order(orderId).webhooks = webhooks
  }

  /** What the stand-in recorded, for a test to read back. */
  recordedRefunds({ payment_id: paymentId } = {}) {
    return [...this.refunds.values()]
      .filter((refund) => paymentId === undefined || refund.payment_id === paymentId)
      .map((refund) => ({ ...refundView(refund), idempotency_key: refund.idempotency_key }))
  }

  recordedEvents({ order_id: orderId, payment_id: paymentId } = {}) {
    return this.events.filter(
      (event) =>
        (orderId === undefined || event.order_id === orderId) &&
        (paymentId === undefined || event.payment_id === paymentId),
    )
  }

  event(id) {
    const event = this.events.find((each) => each.id === id)
    if (!event) throw doesNotExist()
    return event
  }

  /** What the checkout window shows: the order as Razorpay knows it, never what the shop's page says. */
  orderForWindow(orderId) {
    const order = this.#order(orderId)
    return { id: order.id, amount: order.amount, currency: order.currency, status: order.status }
  }

  // ------------------------------------------------------------------ inside

  #order(id) {
    const order = this.orders.get(id)
    if (!order) throw doesNotExist()
    return order
  }

  #payment(id) {
    const payment = this.payments.get(id)
    if (!payment) throw doesNotExist()
    return payment
  }

  #refundsOf(paymentId) {
    return [...this.refunds.values()].filter((refund) => refund.payment_id === paymentId)
  }

  /** The ways a payment may go, as Razorpay documents them. A failed payment can still succeed late. */
  #move(payment, outcome, reason) {
    const from = payment.status
    const allowed = {
      authorized: ['created', 'failed'],
      captured: ['created', 'failed', 'authorized'],
      failed: ['created'],
      refunded: ['authorized'],
    }
    if (!(allowed[outcome] ?? []).includes(from)) {
      throw new Refusal(400, `The stand-in cannot move a ${from} payment to ${outcome}`)
    }
    if (outcome === 'refunded') {
      this.#giveBack(payment)
      return
    }
    if (outcome === 'failed') {
      payment.status = 'failed'
      payment.failure = FAILURES[reason]
      this.#emit('payment.failed', payment)
      return
    }
    if (from !== 'authorized') {
      payment.status = 'authorized'
      payment.failure = null
      this.#emit('payment.authorized', payment)
    }
    if (outcome === 'captured') this.#capture(payment)
  }

  /**
   * Razorpay's auto-refund: an authorized payment that nobody captured within the capture window goes back to the
   * shopper, all of it, with a refund like any other. It was never captured, and never can be.
   */
  #giveBack(payment) {
    const refund = {
      id: newId('rfnd'),
      amount: payment.amount,
      currency: payment.currency,
      payment_id: payment.id,
      notes: {},
      receipt: null,
      created_at: this.now(),
      status: 'processed',
      speed_processed: 'normal',
      speed_requested: 'normal',
      idempotency_key: null,
    }
    this.refunds.set(refund.id, refund)
    payment.amount_refunded = payment.amount
    payment.status = 'refunded'
    this.#emit('refund.created', payment, refund)
    this.#emit('refund.processed', payment, refund)
  }

  #capture(payment) {
    const order = this.orders.get(payment.order_id)
    payment.status = 'captured'
    payment.captured = true
    // A made-up fee: 2% and 18% GST on it.
    payment.tax = Math.round((payment.amount * 36) / 10000)
    payment.fee = Math.round((payment.amount * 200) / 10000) + payment.tax
    order.amount_paid += payment.amount
    order.status = 'paid'
    this.#emit('payment.captured', payment)
    this.#emit('order.paid', payment, null, order)
  }

  /** Records what Razorpay would send to the shop, as it is at this moment. */
  #emit(name, payment, refund = null, order = null) {
    const entities = {}
    if (refund) entities.refund = { entity: refundView(refund) }
    entities.payment = { entity: paymentView(payment) }
    if (order) entities.order = { entity: orderView(order) }
    const body = json({
      entity: 'event',
      account_id: this.accountId,
      event: name,
      contains: Object.keys(entities),
      payload: entities,
      created_at: this.now(),
    })
    const event = {
      id: newId('evt'),
      event: name,
      order_id: payment.order_id,
      payment_id: payment.id,
      refund_id: refund?.id ?? null,
      created_at: this.now(),
      body,
      signature: sign(this.webhookSecret, body),
      webhooks: this.orders.get(payment.order_id).webhooks,
      deliveries: [],
    }
    this.events.push(event)
    for (const listener of this.listeners) listener(event)
  }
}

const doesNotExist = () => new Refusal(400, 'The id provided does not exist')

const collection = (items) => ({ entity: 'collection', count: items.length, items })

function orderView(order) {
  return {
    id: order.id,
    entity: 'order',
    amount: order.amount,
    amount_paid: order.amount_paid,
    amount_due: Math.max(0, order.amount - order.amount_paid),
    currency: order.currency,
    receipt: order.receipt,
    offer_id: null,
    status: order.status,
    attempts: order.attempts,
    notes: notesOf(order.notes),
    created_at: order.created_at,
  }
}

function paymentView(payment) {
  const failure = payment.failure
  const refunded = payment.amount_refunded
  return {
    id: payment.id,
    entity: 'payment',
    amount: payment.amount,
    currency: payment.currency,
    status: payment.status,
    order_id: payment.order_id,
    invoice_id: null,
    international: false,
    method: payment.method,
    amount_refunded: refunded,
    refund_status: refunded === 0 ? null : refunded === payment.amount ? 'full' : 'partial',
    captured: payment.captured,
    description: payment.description,
    card_id: payment.card_id,
    bank: payment.bank,
    wallet: payment.wallet,
    vpa: payment.vpa,
    email: payment.email,
    contact: payment.contact,
    notes: notesOf(payment.notes),
    fee: payment.fee,
    tax: payment.tax,
    error_code: failure ? 'BAD_REQUEST_ERROR' : null,
    error_description: failure?.description ?? null,
    error_source: failure?.source ?? null,
    error_step: failure?.step ?? null,
    error_reason: failure?.reason ?? null,
    acquirer_data: { ...payment.acquirer_data },
    created_at: payment.created_at,
  }
}

function refundView(refund) {
  return {
    id: refund.id,
    entity: 'refund',
    amount: refund.amount,
    currency: refund.currency,
    payment_id: refund.payment_id,
    notes: notesOf(refund.notes),
    receipt: refund.receipt,
    acquirer_data: { arn: null },
    created_at: refund.created_at,
    batch_id: null,
    status: refund.status,
    speed_processed: refund.speed_processed,
    speed_requested: refund.speed_requested,
  }
}

/** What Checkout gives the page's `payment.failed` listener. */
function checkoutError(payment) {
  const { description, source, step, reason } = payment.failure
  return {
    error: {
      code: 'BAD_REQUEST_ERROR',
      description,
      source,
      step,
      reason,
      metadata: { order_id: payment.order_id, payment_id: payment.id },
    },
  }
}
