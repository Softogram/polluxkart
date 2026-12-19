/** After a thrown error Next.js would stay up and fail on every page, so this ends the program. */
export function stopIfWrong() {
  const { API_INTERNAL_URL = '', REVALIDATE_SECRET = '' } = process.env

  const protocol = URL.parse(API_INTERNAL_URL)?.protocol
  if (protocol !== 'http:' && protocol !== 'https:') {
    stop('API_INTERNAL_URL is missing or is not an address')
  }
  if (REVALIDATE_SECRET.length < 32) {
    stop('REVALIDATE_SECRET is missing or shorter than 32 characters')
  }
}

function stop(reason: string) {
  console.error(`${reason}, see web/.env.example`)
  process.exit(1)
}
