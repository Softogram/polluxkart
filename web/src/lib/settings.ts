/** After a thrown error Next.js would stay up and fail on every page, so this ends the program. */
export function stopIfWrong() {
  const protocol = URL.parse(process.env.API_INTERNAL_URL ?? '')?.protocol
  if (protocol === 'http:' || protocol === 'https:') return

  console.error('API_INTERNAL_URL is missing or is not an address, see web/.env.example')
  process.exit(1)
}
