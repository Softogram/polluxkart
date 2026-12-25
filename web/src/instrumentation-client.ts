import { reportInBrowser } from '@/lib/api/report-in-browser'

// Next.js runs this in every browser, before the page reacts to anything. An error that a page of ours catches and
// shows is reported by that page, app/error.tsx.
addEventListener('error', (event) => reportInBrowser(event.error))
addEventListener('unhandledrejection', (event) => reportInBrowser(event.reason))
