/** After a thrown error Next.js would stay up and fail on every page, so this ends the program. */
export function stopIfWrong() {
  const {
    API_INTERNAL_URL = '',
    MEDIA_ADDRESS = '',
    RAZORPAY_CHECKOUT = '',
    REVALIDATE_SECRET = '',
    SITE_PUBLIC_URL = '',
  } = process.env

  const protocol = URL.parse(API_INTERNAL_URL)?.protocol
  if (protocol !== 'http:' && protocol !== 'https:') {
    stop('API_INTERNAL_URL is missing or is not an address')
  }
  if (REVALIDATE_SECRET.length < 32) {
    stop('REVALIDATE_SECRET is missing or shorter than 32 characters')
  }
  // The same rule as in the API's SiteSettings.
  if (!/^(https:\/\/[a-z0-9.-]+|http:\/\/localhost)(:[0-9]+)?$/.test(SITE_PUBLIC_URL)) {
    stop('SITE_PUBLIC_URL is missing or does not look like https://example.com')
  }
  // The same rule as in the API's MediaSettings.
  if (!/^(https:\/\/[a-z0-9.-]+|\/[a-z]+)$/.test(MEDIA_ADDRESS)) {
    stop('MEDIA_ADDRESS is missing or does not look like https://media.example.com')
  }
  if (!RAZORPAY_SCRIPT.test(RAZORPAY_CHECKOUT)) {
    stop("RAZORPAY_CHECKOUT is missing or is not the address of Razorpay's script")
  }
}

/** Razorpay's own script, or its stand-in on this machine over HTTPS (infra/razorpay-stand-in). */
export const RAZORPAY_SCRIPT =
  /^(https:\/\/checkout\.razorpay\.com|https:\/\/localhost(:[0-9]+)?)\/v1\/checkout\.js$/

function stop(reason: string) {
  console.error(`${reason}, see web/.env.example`)
  process.exit(1)
}
