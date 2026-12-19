import { ApiError } from './errors'

/** A fetch that gives up after some time, and fails with an ApiError when no answer comes. */
export const sendWithin =
  (milliseconds: number, options?: RequestInit) =>
  async (request: Request): Promise<Response> => {
    const signal = AbortSignal.any([request.signal, AbortSignal.timeout(milliseconds)])
    try {
      return await fetch(request, { ...options, signal })
    } catch (cause) {
      // The page itself stopped the call, for example because the shopper left.
      if (request.signal.aborted) throw cause
      const requestId = request.headers.get('X-Request-Id')
      throw new ApiError({ code: 'unreachable', status: 0, requestId, cause })
    }
  }
