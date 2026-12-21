import type { Route } from 'next'

/**
 * The pages of the texts that every account agrees to. #170 builds them, and until then they answer "not
 * found", before the launch. They are typed as addresses already, so every link to them is one of these.
 */
export const TERMS = '/terms' as Route
export const PRIVACY = '/privacy' as Route
