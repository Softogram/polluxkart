import type { components } from '@/lib/api/schema'

export type Account = components['schemas']['AdminAccountView']
export type AccountSummary = components['schemas']['AdminAccountSummary']

/** Plain words for what the API calls a role. */
export const ROLES: Record<Account['role'], string> = { CUSTOMER: 'Shopper', ADMIN: 'Admin' }

/** Plain words for what the API calls a status. */
export const STATUSES: Record<Account['status'], string> = {
  ACTIVE: 'Active',
  DISABLED: 'Disabled',
}

/** Such as "A password and Google". */
export function waysToSignIn({ signsInWithPassword, signsInWithGoogle }: Account): string {
  if (signsInWithPassword && signsInWithGoogle) return 'A password and Google'
  if (signsInWithPassword) return 'A password'
  if (signsInWithGoogle) return 'Google'
  return 'Neither a password nor Google yet'
}
