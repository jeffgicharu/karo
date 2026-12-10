# 19. One web app for the dashboard and the parent portal, built to be read by everyone

- Status: accepted
- Date: 2026-12-10

## Context

Bursars and head teachers need a dashboard: the day's money, the term's collections, the review queue,
arrears, reports and an audit trail. Parents need a portal on their phones: each child's balance, how to pay,
statements and receipts. Both read a lot and change little.

The person who presents Karo has low vision. Accessibility is a requirement, checked on every screen, not a
finishing touch.

## Decision

- **One React and TypeScript app** under `/app/`, with a staff area and a parent area chosen by the
  signed-in role. Built with Vite into the same nginx image as the product site, so it costs no extra
  container or memory on the server.
- **Reads through GraphQL, changes through REST.** The ledger's GraphQL API (Spring for GraphQL) answers each
  screen in one request, with the school or the parent's phone always taken from the sign-in, never from an
  argument. Decisions (applying a payment, a refund, reminders) stay on the existing REST endpoints, which
  validate and audit them.
- **No component library.** Every control is plain HTML with the behaviour written out, so its accessibility
  is ours to check:
  - each page's heading takes focus on arrival and sets the page title, so screen readers announce the new
    page;
  - tables are real tables, and turn into labelled cards whenever their text no longer fits, measured with a
    container query, so phones, sidebars and enlarged text never cause sideways scrolling;
  - dialogs use the native `dialog` element, which keeps focus inside and returns it afterwards;
  - charts are labelled bars with the value written beside each, with the same figures in a table;
  - the result of each action is announced in a live region;
  - status is always words with an icon, never colour alone.
- **The site's cash-book look**, with colours re-checked for the denser screens: every text colour has at
  least 4.5:1 contrast on every surface in both themes, and control borders at least 3:1.
- **Checked, not assumed.** Every screen is audited in both themes at 1280 px and 390 px, at 200% text and at
  200% page zoom, with axe-core for WCAG 2.2 AA and a check for sideways scrolling; keyboard paths through
  the main tasks are walked by script. The method and results are in `docs/accessibility.md`.
- **Nothing inline.** No inline scripts or style attributes, so the site's strict Content-Security-Policy
  covers the app unchanged.

## Alternatives considered

- **Two apps**, one per audience. Cleaner separation, but twice the build and the same components.
- **A component library** (for example a headless UI kit). Faster to start, but its markup and focus
  behaviour would need the same checking, with less control over fixing what fails.
- **Server-rendered pages.** Simple and fast, but the review queue's dialogs and live updates suit a client
  app, and the GraphQL API is part of what Karo demonstrates.

## Consequences

- The JavaScript bundle is about 130 KB compressed; splitting routes is possible later if it matters on slow
  connections.
- Accessibility checks run by hand before each frontend release for now; M8 moves them into CI.
