import type { Instrumentation } from 'next'

/** Next.js calls this once, before the website answers anybody. */
export async function register() {
  if (process.env.NEXT_RUNTIME === 'nodejs') (await import('@/lib/settings')).stopIfWrong()
}

/** Next.js calls this for every error while it builds an answer, and has written it into the log by itself. */
export const onRequestError: Instrumentation.onRequestError = async (error, _, { routePath }) => {
  if (process.env.NEXT_RUNTIME === 'nodejs') {
    const { reportOnServer } = await import('@/lib/api/report-on-server')
    reportOnServer(error, routePath)
  }
}
