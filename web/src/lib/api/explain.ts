import { SHOP_NAME } from '@/lib/shop'
import { ApiError, type ErrorCode, type FieldError } from './errors'
import { GENERAL } from './general'

const NOT_AVAILABLE = `${SHOP_NAME} is not available for a moment. Please try again soon.`

/**
 * What a shopper reads. A new code of the API has no sentence here and fails the type check.
 * The general one is for mistakes in our own code, which a shopper can do nothing about.
 */
const SENTENCES: Record<ErrorCode, string> = {
  account_being_deleted:
    'Somebody is deleting this account just now, so no new order can begin. If it is still open in ten minutes, please try again.',
  account_deleted: 'This account was deleted, so nobody can use it any more.',
  account_is_admin:
    "An admin's account cannot be changed here. Admins are added and removed with a command on the shop's computer.",
  account_not_found: 'This account does not exist any more.',
  address_not_found: 'This address does not exist any more.',
  already_reviewed:
    'You have reviewed this product already. You can change your review on this page.',
  area_covers_nothing:
    'An area covers at least one state, district, pincode or circle. Please choose what it covers.',
  area_name_taken: 'There is a delivery area with this name already. Please choose another name.',
  area_not_found: 'This delivery area does not exist any more.',
  authenticator_exists: 'You have set up an app already. Please load this page again.',
  brand_exists:
    'There is a brand with this name or web address already. Please choose another name, or go back and change that one.',
  brand_not_found: 'This brand does not exist any more.',
  brand_in_use:
    'A product has this brand, so it cannot be deleted. Give its products another brand first.',
  cancel_reason_needed: 'Please choose why the order is cancelled.',
  cause_does_not_fit:
    'Damage and loss only take units away. For units that turned up, choose a counting correction.',
  cash_collected_already:
    'Somebody recorded the cash of this order already. Please look at the order again.',
  // Only a mistake of our own page causes this: it makes a new key for each dialog.
  cash_key_reused: GENERAL,
  cash_needs_delivery:
    'Cash on Delivery can only be offered where the shop delivers in a number of days.',
  cash_not_owed: 'The shop owes no cash of this order now. Please look at the order again.',
  cash_not_recorded:
    'Record the cash of this order first: a return of an order paid in cash is accepted once its cash is recorded.',
  cash_paid_back_already:
    'Somebody recorded the cash paid back of this order already. Please look at the order again.',
  cash_limits_too_high:
    'With these limits, one shopper could owe two lakh rupees or more in cash at once, which the law does not allow. Please lower the highest total or the number of orders.',
  cart_full:
    'Your cart holds as many different products as it can. Please remove one that you no longer want.',
  category_exists: 'There is such a category already. Please choose another name.',
  category_in_use: 'Products or other categories stand in this one. Move or delete them first.',
  category_look_only_at_the_top:
    'Only a category at the top has a picture and an icon. To move this one into another, remove them under "On the front page" first.',
  category_not_found: 'This category does not exist any more.',
  category_picture_unknown: 'This picture is not in the shop any more. Please upload it again.',
  category_too_deep: 'A category that stands inside another one cannot hold categories itself.',
  cod_not_available:
    'Cash on Delivery is not possible for this order any more. Please choose to pay online.',
  courier_exists:
    'There is a courier with this name already. Please choose another name, or go back and change that one.',
  courier_hidden:
    'The shop no longer offers this courier. Please choose another one, or offer it again on its page.',
  courier_not_found: 'We could not find this courier. Please go back to the list of couriers.',
  correction_key_reused: GENERAL,
  coupon_code_invalid: 'A code has three to twenty letters and digits, without spaces or signs.',
  coupon_dates_invalid: 'The last day cannot come before the first day.',
  coupon_exists: 'There is a coupon with this code already. Please choose another code.',
  coupon_limit_below_uses:
    'More orders have used this coupon already. Please choose a limit of at least as many.',
  coupon_not_found: 'We could not find this coupon. Please go back to the list of coupons.',
  coupon_refused:
    'This coupon cannot be used on this order any more. Please look at your order again.',
  coupon_value_invalid:
    'Please check the amounts. A share is a whole percent from one to ninety, and an amount is from one rupee to one lakh.',
  concurrent_update:
    'Somebody changed this at the same time. Please load the page again and repeat your change.',
  delivery_address_not_found:
    'This address is not in your address book any more. Please choose another one, or add it again.',
  days_do_not_fit:
    'Days are whole numbers from one to thirty, and the first is not more than the second.',
  delivered_before_shipping:
    'The parcel left the shop after this day, so it cannot have been delivered on it. Please give a later day.',
  delivered_in_the_future:
    'This day has not come yet in India. Please give today or an earlier day.',
  challan_not_found: 'There is no such delivery challan.',
  challan_unavailable:
    'The delivery challan cannot be fetched just now. Please try again in a moment.',
  credit_note_not_found:
    'There is no credit note. An order gets one when it comes back and its invoice is taken back.',
  credit_note_unavailable:
    'The credit note cannot be fetched just now. Please try again in a moment.',
  csrf_invalid: 'This page was open for too long. Please load it again and repeat your last step.',
  everywhere_else_stays:
    'Everywhere else always stands last and covers what no area covers, so it cannot be renamed, moved or deleted.',
  eway_bill_needed:
    'This parcel needs an e-way bill. Make it on the e-way bill portal, then type its number.',
  eway_bill_number_invalid:
    'An e-way bill number has twelve digits. Please type it as the portal shows it.',
  eway_bill_number_used:
    'Another parcel has this e-way bill number already. Please check the number on the portal.',
  forbidden: 'Your account is not allowed to do this.',
  google_email_unconfirmed:
    'Google has not confirmed your email address yet. Confirm it there first, or use your email address and a password here.',
  google_failed:
    'Signing in with Google did not work. Please try again, or use your email address and password.',
  google_not_linked:
    'This email address has an account here already. Please sign in with your password. If you have none or forgot it, we send you a link to choose one.',
  gstin_mistyped:
    'A letter or digit is wrong, because the last one does not fit the others. Please compare it with the GST certificate.',
  gstin_of_another_state:
    'The first two digits do not belong to the state that you chose. Please check the number and the state.',
  idempotency_key_reused:
    'This change was saved already. Please load the page again, and look at the history before you repeat it.',
  internal_error: GENERAL,
  illegal_transition: 'This order cannot do that now. Please load the page to see where it stands.',
  // It must not tell whether the address has an account.
  invalid_credentials:
    'This email address and this password do not belong together. Please check both. If your account is new, open the link in our email first.',
  invoice_not_found: 'There is no invoice yet. An order gets it when it is shipped.',
  invoice_numbers_used_up:
    'No invoice number is left in this financial year, because GST allows no longer ones. Please ask whoever looks after the website.',
  invoice_prefix_in_use:
    'This financial year has invoices already, and all of them begin with the same prefix. It can change once the next year has begun in April.',
  invoice_prefix_reserved:
    'The numbers of credit notes begin with CN and those of delivery challans with DC, so no invoice can. Please choose other letters.',
  invoice_settings_incomplete:
    'The tax settings lack something that every invoice says. Please fill them in first.',
  invoice_state_changed:
    'The shop has moved to another state since this order was placed, so its GST does not fit an invoice any more. Please ask your accountant before you ship it.',
  invoice_taken_back:
    'A credit note took this invoice back, so its goods cannot be sent again with a delivery challan.',
  invoice_unavailable: 'The invoice cannot be fetched just now. Please try again in a moment.',
  link_expired: 'This link no longer works. It is too old, or you have used it already.',
  malformed_body: GENERAL,
  method_not_allowed: GENERAL,
  // Only a mistake of our own page causes this: it makes a new key for each press.
  move_key_reused: GENERAL,
  move_note_needed: 'Please say in the note why.',
  name_without_letters:
    'Please use at least one letter from A to Z, because the web address is made from the name.',
  not_enough_stock:
    'Too few are left of something in your order, because others bought it meanwhile. Please look at your order again.',
  not_in_cart: 'This is not in your cart any more. Please load the page again.',
  not_received:
    'Only a shopper who received this product can review it. Once an order of it has reached you, you can write one.',
  not_on_sale: 'This is not on sale any more, so it cannot go into your cart.',
  not_paid_in_cash: 'This order is paid online, so there is no cash of it to record.',
  note_needed: 'Please say in the note what happened.',
  not_acceptable: GENERAL,
  not_found: 'We could not find what you were looking for.',
  order_does_not_fit:
    'The list of areas changed while you looked at it. Please load the page again and move the area once more.',
  order_being_placed: 'We are still placing your order. Please wait a moment and try again.',
  order_being_shipped:
    'Shipping of this order began already, so it can only be finished now, as its page shows.',
  // Only a mistake between our own services causes these two, when an order holds stock.
  order_holds_stock: GENERAL,
  // Only a mistake of our own page causes this: it makes a new key for other choices.
  order_key_reused: GENERAL,
  order_not_ready: 'Something in your order needs a look first. Please check it on this page.',
  order_not_awaiting_payment:
    'This order does not wait for a payment, so there is nothing to pay here.',
  order_not_delivered:
    'This order is not delivered, so the courier has no cash of it. Mark it as delivered first.',
  order_not_found: 'We could not find this order.',
  order_status_changed:
    'Somebody changed this order since you looked. Please load the page and look at it again.',
  orders_not_finished:
    'An order of yours is not finished yet, so your account stays as it is. Please finish it first.',
  out_of_stock: 'This is out of stock just now, so it cannot go into your cart.',
  password_too_common: 'This password is easy to guess. Please choose another one.',
  payload_too_large: 'This is too large to send. Please shorten it, or choose a smaller file.',
  payback_amount_wrong:
    "The cash paid back is the whole total of the order. Please check the amount on the bank's receipt.",
  // Only a mistake of our own page causes this: it makes a new key for each dialog.
  payback_key_reused: GENERAL,
  payment_attempts_used_up:
    'This order cannot be paid here any more, and nothing was charged. Please place a new order.',
  payment_being_checked:
    'We have a payment for this order and are checking it. Please do not pay again.',
  payment_being_created: 'We are still starting your payment. Please wait a moment and try again.',
  payment_check_unavailable:
    'We could not check your payment just now. Please do not pay again, and check again in a moment.',
  payment_not_verified:
    'This payment does not fit your order. If money left your account, please do not pay again, and tell us the number of your order.',
  payment_too_late:
    'The time to pay this order is over, and nothing was charged. Please place a new order.',
  payment_unavailable:
    'We could not reach our payment partner just now. Your order is saved, and nothing was charged.',
  product_not_on_sale: 'This product is not on sale any more, so it cannot go into your wishlist.',
  picture_store_unavailable: 'The picture could not be saved. Please try again in a moment.',
  picture_unreadable:
    'This is no picture that we can read. Please save it again with another program, or choose another one.',
  picture_wrong_size: 'This picture is too small or too large. Please choose another one.',
  price_above_mrp: 'Nobody may sell above the MRP. Please check both amounts.',
  price_changed: 'The total changed since you looked. Please check your order and place it again.',
  product_category_fixed:
    'Its specifications belong to the category that it is in. Please remove them first, and then choose another category.',
  product_exists:
    'There is a product with this name or web address already. Please choose another name, or go back and change that one.',
  product_incomplete: 'Something that shoppers must see would be missing. Please fill it in first.',
  product_not_found: 'This product does not exist any more.',
  product_not_published: 'Shoppers have never seen this product, so you can delete it.',
  product_pictures_wrong:
    'A picture or a choice on this page does not exist any more. Please load the page again and choose once more.',
  product_was_shown:
    'Shoppers have seen this product, and an order may name it, so it stays. You can take it off sale.',
  products_not_comparable:
    'Only products of one category can be compared. Others have no specifications in common.',
  quantity_limit: 'Your cart holds at most ten of one product. Please choose fewer.',
  rate_limited: 'That was a lot in a short time. Please wait a minute and try again.',
  reservation_not_found: GENERAL,
  service_unavailable: NOT_AVAILABLE,
  review_not_found: 'This review does not exist any more. Please load this page again.',
  review_changed:
    'The shopper changed this review while you read it. Please read it again before you decide.',
  review_decided:
    'Another admin decided about this review a moment ago. The page shows what they decided.',
  return_window_over: 'The time to ask for a return of this order has ended.',
  replacement_in_progress:
    'Somebody is accepting a replacement of this order just now. Please look at the order again.',
  replacement_out_of_stock:
    'The shop has too few in stock to send a replacement now. The shopper can have a refund instead.',
  session_not_found: 'This device is signed out already.',
  sign_in_again:
    'You signed in a while ago. Please sign in with Google once more, so that we know it is you.',
  signature_not_found: 'There is no signature yet.',
  signature_unreadable:
    'This is no picture that we can read. Please save it again with another program, or choose another one.',
  signature_wrong_size: 'This picture is too small or too large. Please choose another one.',
  sku_code_exists: 'Another version has this code already. Please choose another one.',
  sku_exists: 'There is a version with the same choices already. Please change that one.',
  sku_not_found: 'This version does not exist any more.',
  sku_options_wrong:
    'The specifications of the category have changed. Please load the page again and choose once more.',
  spec_field_contradiction:
    'These answers do not fit together. In a list, each line must be different.',
  spec_field_exists: 'This category has a specification with this name already.',
  spec_field_in_use:
    'A product has a value for this specification, so it stays. Remove the value there first.',
  spec_field_not_found: 'This specification does not exist any more.',
  spec_value_wrong:
    'The specifications of the category have changed. Please load the page again and fill them in once more.',
  state_charges_utgst:
    'In this union territory a shop charges UTGST, another kind of GST that we cannot work out yet. Please choose another state.',
  stock_too_low:
    'There are not that many units in the shop that are free. Units held for orders cannot be taken away.',
  too_many_addresses:
    'You have as many addresses as we can keep. Please delete one that you no longer need.',
  too_many_exports:
    'You have downloaded five copies of your data today, which is the most for one day. Please try again tomorrow.',
  totp_required: 'Please enter the code from your authenticator app first.',
  tracking_not_correctable:
    'This parcel was delivered or came back since you looked, so its tracking number stays as it is. Please load the page and look at it again.',
  tracking_number_changed:
    'Somebody corrected this tracking number since you looked. Please load the page and look at the number again.',
  tracking_number_invalid: 'A tracking number has one to forty letters, digits or signs.',
  tracking_number_unchanged:
    'This is the tracking number that the parcel has now. Please type the right one.',
  tracking_page_invalid:
    "This is not a web address that a browser can open. Please copy it from the courier's website, without spaces.",
  tracking_page_not_https:
    "A tracking page begins with https://, so that shoppers never land on an unsafe page. Please copy the address from the courier's website.",
  tracking_page_number_too_early:
    'Please write {number} after the name of the website, such as https://courier.example/track/{number}.',
  tracking_page_without_number:
    'Please write {number} once, where the tracking number of a parcel goes, and no other curly brackets.',
  unauthenticated: 'Please sign in to go on.',
  unreachable: `We could not reach ${SHOP_NAME}. Check your connection and try again.`,
  unreadable_answer: GENERAL,
  unsupported_media_type: GENERAL,
  units_back_invalid:
    'Give each line a number of units back on sale, from none up to the units that were sent.',
  validation_failed: 'Please check what you entered.',
  // Only Razorpay's servers call the address for its messages, never a page of the shop.
  webhook_signature_invalid: GENERAL,
  wishlist_full: 'Your wishlist is full. Remove something from it to save this.',
  write_off_note_needed: 'Please say in the note for the shop why units are written off.',
  wrong_code:
    'This code is not right, or you have used it already. Wait until the app shows the next one, and enter that.',
  wrong_current_password: 'This is not your current password. Please try again.',
  wrong_password: 'This is not the password that you chose. Please try again.',
}

/** Errors that are about one field, although the API checks it only after all the others. */
const FIELD_OF: Partial<Record<ErrorCode, string>> = {
  area_name_taken: 'name',
  brand_exists: 'name',
  cancel_reason_needed: 'reason',
  cash_needs_delivery: 'cashOnDelivery',
  category_exists: 'name',
  courier_exists: 'name',
  coupon_code_invalid: 'code',
  coupon_exists: 'code',
  coupon_dates_invalid: 'endsOn',
  coupon_limit_below_uses: 'totalLimit',
  category_too_deep: 'parent',
  category_look_only_at_the_top: 'parent',
  category_picture_unknown: 'picture',
  cause_does_not_fit: 'cause',
  days_do_not_fit: 'mostDays',
  delivered_before_shipping: 'deliveredOn',
  delivered_in_the_future: 'deliveredOn',
  eway_bill_needed: 'ewayBillNumber',
  eway_bill_number_invalid: 'ewayBillNumber',
  eway_bill_number_used: 'ewayBillNumber',
  gstin_mistyped: 'gstin',
  gstin_of_another_state: 'gstin',
  invoice_prefix_in_use: 'invoicePrefix',
  invoice_prefix_reserved: 'invoicePrefix',
  note_needed: 'note',
  move_note_needed: 'note',
  name_without_letters: 'name',
  password_too_common: 'password',
  spec_field_exists: 'label',
  price_above_mrp: 'pricePaise',
  product_category_fixed: 'category',
  product_exists: 'name',
  sku_code_exists: 'code',
  state_charges_utgst: 'state',
  tracking_number_invalid: 'number',
  tracking_number_unchanged: 'trackingNumber',
  tracking_page_invalid: 'trackingPage',
  tracking_page_not_https: 'trackingPage',
  tracking_page_number_too_early: 'trackingPage',
  tracking_page_without_number: 'trackingPage',
  wrong_code: 'code',
  wrong_current_password: 'currentPassword',
  wrong_password: 'password',
}

const FIELD_SENTENCES: Record<FieldError['code'], string> = {
  required: 'Please fill this in.',
  invalid_length: 'This is too short or too long.',
  invalid_format: 'This does not look right. Please check it.',
  out_of_range: 'This is too small or too large.',
  invalid: 'Please check this.',
}

/** One sentence for any error. Show the request id next to it, so that support finds the log. */
export function explain(error: unknown): string {
  if (!(error instanceof ApiError)) return GENERAL
  // Here it is our own server that gets no answer, and the shopper's connection is fine.
  if (error.code === 'unreachable' && typeof window === 'undefined') return NOT_AVAILABLE
  if (error.waitSeconds) {
    const minutes = Math.ceil(error.waitSeconds / 60)
    const wait = minutes === 1 ? 'a minute' : `${minutes} minutes`
    return `That was a lot in a short time. Please wait ${wait} and try again.`
  }
  return explainCode(error.code)
}

/** For a code that came in the address of a page. Anybody can write one, but only we write sentences. */
export function explainCode(code: string): string {
  return sentenceFor(SENTENCES, code) ?? GENERAL
}

export interface Mistakes<Field extends string> {
  /** For the "error" of each Field. */
  fields: Partial<Record<Field, string>>
  /** For the FormAlert above the form. */
  form: string | null
}

/**
 * Sorts the mistakes that the API found in a form onto its fields. The names are those of the API,
 * such as "address.pincode". What belongs to no field is for the alert, and is never dropped.
 */
export function mistakesIn<Field extends string>(
  error: unknown,
  names: readonly Field[],
): Mistakes<Field> {
  const found = error instanceof ApiError ? error.fieldErrors : []
  if (found.length > 0) return sortMistakes(found, names)

  const about = names.find((name) => error instanceof ApiError && name === FIELD_OF[error.code])
  if (!about) return { fields: {}, form: explain(error) }
  return { fields: { [about]: explain(error) } as Mistakes<Field>['fields'], form: null }
}

/** The browser finds some mistakes itself, and they read the same as those that the API finds. */
export function sortMistakes<Field extends string>(
  found: readonly FieldError[],
  names: readonly Field[],
): Mistakes<Field> {
  const fields: Mistakes<Field>['fields'] = {}
  let other = false
  for (const { field, code } of found) {
    const name = names.find((known) => known === field)
    if (name) fields[name] ??= sentenceFor(FIELD_SENTENCES, code) ?? FIELD_SENTENCES.invalid
    else other = true
  }
  const form = 'Something else in this form was not accepted. Please check it and try again.'
  return { fields, form: other ? form : null }
}

/** The API may be newer than this page and send a code that is not in the list. */
function sentenceFor(sentences: Record<string, string>, code: string): string | undefined {
  return Object.hasOwn(sentences, code) ? sentences[code] : undefined
}
