// Sends Razorpay's messages to the shop (webhooks), signed as Razorpay signs them.
// Razorpay waits 5 seconds for an answer of 2xx, and tries again for 24 hours. The stand-in tries
// again five times within half a minute, so that a test can see it happen.

import { sign } from './razorpay.mjs'

const AGAIN_AFTER = [1000, 2000, 4000, 8000, 16000]

const sleep = (milliseconds) => new Promise((done) => setTimeout(done, milliseconds))

export class Webhooks {
  constructor({ address, timeout = 5000, againAfter = AGAIN_AFTER }) {
    this.address = address
    this.timeout = timeout
    this.againAfter = againAfter
    // Sent one after the other, in the order they happened. Razorpay promises no order, and a test
    // that needs another sends the events itself.
    this.queue = Promise.resolve()
  }

  /** What Razorpay does with a new event: send it once, and again later while it fails. */
  automatically(event) {
    if (!this.address || event.webhooks !== 'auto') return
    this.queue = this.queue.then(() => this.#tryAgainWhileItFails(event, 0))
  }

  /**
   * Sends one event as a test asks: `times` times, one after the other or all at the same moment,
   * after waiting `delay_ms`, and with the right signature or a wrong one.
   */
  async send(event, { times = 1, at_once: atOnce = false, delay_ms: delay = 0, signature = 'right' } = {}) {
    await sleep(delay)
    if (atOnce) return Promise.all(Array.from({ length: times }, () => this.#once(event, signature)))
    const deliveries = []
    for (let time = 0; time < times; time++) deliveries.push(await this.#once(event, signature))
    return deliveries
  }

  async #tryAgainWhileItFails(event, tries) {
    const delivery = await this.#once(event, 'right')
    if (delivery.status >= 200 && delivery.status < 300) return
    if (tries < this.againAfter.length) {
      // Not in the queue, so a shop that is down for a while holds up no other event.
      setTimeout(() => this.#tryAgainWhileItFails(event, tries + 1), this.againAfter[tries])
    }
  }

  async #once(event, signature) {
    const headers = {
      'Content-Type': 'application/json',
      'User-Agent': 'Razorpay-Webhook/v1',
      'X-Razorpay-Event-Id': event.id,
      'X-Razorpay-Signature': signature === 'wrong' ? sign('not-the-webhook-secret', event.body) : event.signature,
    }
    const started = Date.now()
    let status = null
    let error = null
    try {
      const answer = await fetch(this.address, {
        method: 'POST',
        headers,
        body: event.body,
        signal: AbortSignal.timeout(this.timeout),
      })
      await answer.arrayBuffer()
      status = answer.status
    } catch (failure) {
      error =
        failure.name === 'TimeoutError'
          ? `no answer within ${this.timeout} milliseconds`
          : String(failure.cause?.code ?? failure.message)
    }
    const delivery = { at: new Date(started).toISOString(), milliseconds: Date.now() - started, signature, status, error }
    event.deliveries.push(delivery)
    return delivery
  }
}
