import type { paths } from './schema'

const SIGNATURE = '/api/v1/admin/invoices/settings/signature' satisfies keyof paths

/**
 * Where an admin's browser finds the picture of the signature, for an <img>. Nobody else gets it. The address names
 * the picture, so that a page shows a new one as soon as it was saved.
 */
export const addressOfSignature = (sha256: string) => `${SIGNATURE}?picture=${sha256}`
