import type { StartedPayment } from '@/lib/payments'

/** What the API answers for a payment of the waiting order PK2612-00043, which costs ₹60,047.50. */
export const STARTED: StartedPayment = {
  attempt: 1,
  keyId: 'rzp_test_StandInOnly000',
  razorpayOrderId: 'order_Qs9vE2kXb1T0aZ',
  amountPaise: 6004750,
  currency: 'INR',
  payBefore: '2026-12-23T05:10:00Z',
  secondsLeft: 1385,
}

export const SCRIPT = 'https://localhost:8444/v1/checkout.js'
