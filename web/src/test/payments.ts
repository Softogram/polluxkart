import type { RazorpayPaid, StartedPayment } from '@/lib/payments'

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

/** What Razorpay's window reports of a payment for it. */
export const REPORT: RazorpayPaid = {
  razorpay_payment_id: 'pay_Qs9vE2kXb1T0aY',
  razorpay_order_id: STARTED.razorpayOrderId,
  razorpay_signature: '0d4e745a1838664ad6c9c9902212a32d627d68e917290b0ad5f08ff4561bc50f',
}

export const SCRIPT = 'https://localhost:8444/v1/checkout.js'
