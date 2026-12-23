import type { Metadata } from 'next'
import { redirect } from 'next/navigation'
import { PageFailed } from '@/components/states/PageFailed'
import { ApiError, unwrap } from '@/lib/api/errors'
import { serverApi } from '@/lib/api/server'
import { SHOP_NAME } from '@/lib/shop'
import { codeAddress, pageAfterSignIn } from '@/lib/sign-in'
import { CodeForm } from './CodeForm'
import { SetUpApp } from './SetUpApp'

export const metadata: Metadata = {
  title: 'Enter your code',
  description: `The second step of signing in, for the people who run ${SHOP_NAME}.`,
}

/** Where an admin goes on after the password. A page that the API refuses without a code leads here. */
export default async function CodePage({ searchParams }: PageProps<'/login/code'>) {
  const { next: asked } = await searchParams
  const next = pageAfterSignIn(Array.isArray(asked) ? asked[0] : asked)
  let app
  try {
    app = await unwrap(serverApi.GET('/api/v1/me/authenticator'))
  } catch (error) {
    // A shopper needs no code.
    if (error instanceof ApiError && error.code === 'forbidden') redirect(next)
    return <PageFailed error={error} page={codeAddress(next)} />
  }

  return app.setUp ? (
    <>
      <h1 className="text-2xl font-bold">Enter your code</h1>
      <p>Open the authenticator app on your phone. It shows six digits for {SHOP_NAME}.</p>
      <CodeForm next={next} />
      <p className="text-sm">
        Did you lose your phone? Ask whoever runs the server. They can let you set up another one.
      </p>
    </>
  ) : (
    <>
      <h1 className="text-2xl font-bold">Set up your authenticator app</h1>
      <p>
        An authenticator app on your phone shows six new digits every 30 seconds. You need them each
        time you sign in. So nobody can open the admin area with your password alone.
      </p>
      <SetUpApp next={next} />
    </>
  )
}
