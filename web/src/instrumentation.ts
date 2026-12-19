/** Next.js calls this once, before the website answers anybody. */
export async function register() {
  if (process.env.NEXT_RUNTIME === 'nodejs') (await import('@/lib/settings')).stopIfWrong()
}
