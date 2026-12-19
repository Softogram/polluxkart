/** The API will call this after a change in the catalog, so that cached pages are built again (ticket #72). */
export function POST() {
  return new Response(null, { status: 501 })
}
