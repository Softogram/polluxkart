// The stand-in for Razorpay's Checkout script (https://checkout.razorpay.com/v1/checkout.js).
// A page uses it exactly as it uses the real one:
//
//   const checkout = new Razorpay({ key, order_id, name, image, handler, modal: { ondismiss } })
//   checkout.on('payment.failed', (response) => ...)
//   checkout.open()
//
// It opens the stand-in's window in a frame of its own address over the page, as Razorpay does.
;(() => {
  const script = document.currentScript
  const home = new URL(script.src).origin

  // What Razorpay's script makes of `image` (read in it on 2026-12-25): a picture inside its own address and a web
  // address stay as they are, and any other text is an address on the shop's page, also base64 without its beginning.
  const pictureAt = (image) => {
    if (typeof image !== 'string' || !image) return ''
    if (/^data:image\/[^;]+;base64/.test(image) || image.startsWith('http')) return image
    return new URL(image, location.href).href
  }

  class Razorpay {
    constructor(options) {
      if (!options || typeof options.key !== 'string' || !options.key) throw new Error('Razorpay: key is required')
      if (typeof options.order_id !== 'string' || !options.order_id) {
        throw new Error('Razorpay: order_id is required')
      }
      this.options = options
      this.listeners = {}
      this.overlay = null
      this.onMessage = (event) => this.#heard(event)
    }

    on(name, listener) {
      ;(this.listeners[name] ??= []).push(listener)
    }

    open() {
      if (this.overlay) return
      const { key, order_id, name, image, description, prefill = {}, modal = {} } = this.options
      const address = new URL('/_stub/checkout', home)
      const asked = {
        key,
        order_id,
        name: name ?? '',
        description: description ?? '',
        email: prefill.email ?? '',
        contact: prefill.contact ?? '',
        escape: modal.escape === false ? '0' : '1',
        parent: location.origin,
      }
      for (const [field, value] of Object.entries(asked)) address.searchParams.set(field, value)

      const overlay = document.createElement('div')
      overlay.dataset.razorpayStandIn = ''
      overlay.style.cssText =
        'position:fixed;inset:0;z-index:2147483647;display:flex;align-items:center;justify-content:center;' +
        'background:rgba(0,0,0,0.6)'
      const frame = document.createElement('iframe')
      frame.title = 'Razorpay'
      frame.src = address.href
      frame.style.cssText =
        'width:min(100%,26rem);height:min(100%,40rem);border:0;border-radius:0.5rem;background:#fff'
      overlay.append(frame)
      document.body.append(overlay)
      this.overlay = overlay
      this.frame = frame
      window.addEventListener('message', this.onMessage)
      frame.addEventListener(
        'load',
        () => {
          frame.focus()
          // As Razorpay's script does: a message, because a picture is too long for an address.
          frame.contentWindow.postMessage({ kind: 'options', image: pictureAt(image) }, home)
        },
        { once: true },
      )
    }

    close() {
      if (!this.overlay) return
      window.removeEventListener('message', this.onMessage)
      this.overlay.remove()
      this.overlay = null
    }

    #heard(event) {
      // Only the window that this page opened may speak for Razorpay.
      if (event.origin !== home || event.source !== this.frame.contentWindow) return
      const { kind, response } = event.data ?? {}
      if (kind === 'paid') {
        this.close()
        this.options.handler?.(response)
      } else if (kind === 'failed') {
        // The window stays open, and the shopper may try again or close it.
        for (const listener of this.listeners['payment.failed'] ?? []) listener(response)
      } else if (kind === 'dismissed') {
        this.close()
        this.options.modal?.ondismiss?.()
      }
    }
  }

  window.Razorpay = Razorpay
})()
