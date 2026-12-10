# Accessibility

The dashboard and the parent portal are checked screen by screen before each release. This page records the
method and the latest results.

## What is checked

For every screen, signed in as the right role:

| Check | How |
|---|---|
| WCAG 2.2 AA, including contrast | axe-core, in light and dark themes, at 1280 px, 390 px and 640 px wide |
| No sideways scrolling | the page's width compared with the window's, at every size below |
| Text at 200% | the browser's default font size doubled (as a reader sets it), at 1280 px |
| Page zoom at 200% | a 640 px window, which is what 200% zoom gives on a 1280 px screen |
| Overlap | screenshots of every combination, looked at |
| Keyboard | scripted walks: focus order and visible focus on every control, the skip link, dialogs opening and closing with focus returned, a payment decided and a parent signed in using only the keyboard |
| Screen readers | the accessibility tree: landmarks, one h1 per page, named tables, lists and controls, announcements after actions |

Colour contrast was also computed for every text and background pair in the design tokens: all are at least
4.5:1 in both themes, including text on the tinted status backgrounds.

## Screens

| Screen | Address | Who |
|---|---|---|
| Sign in (staff and parent tabs) | `/app/sign-in` | Anyone |
| Overview | `/app/overview` | Bursar, head teacher |
| Review queue | `/app/queue` | Bursar, head teacher |
| A payment, with its decisions | `/app/queue/{id}` and `/app/payments/{id}` | Bursar, head teacher |
| Payments | `/app/payments` | Bursar, head teacher |
| Students | `/app/students` | Bursar, head teacher |
| A student: guardians, receipts, statement | `/app/students/{id}` | Bursar, head teacher |
| Arrears, with fee reminders | `/app/arrears` | Bursar, head teacher |
| Reports | `/app/reports` | Bursar, head teacher |
| Audit log | `/app/audit` | Bursar, head teacher |
| Your children | `/app/family` | Parent |
| A child: balance, how to pay, receipts, statement | `/app/family/{id}` | Parent |
| Page not found | any other address under `/app/` | Anyone |
| Product site: home, status, not found | `/`, `/status/`, `/404.html` | Anyone |
| API reference, with requests sent from the page | `/developers/` | Anyone |
| GraphQL explorer | `/developers/graphql/` | Anyone |
| Architecture and engineering | `/architecture/`, `/engineering/` | Anyone |

## Latest results

10 December 2026, after the due dates, recorded refunds and payment-detail changes, against a local stack with
the replayed term:

- The twelve changed staff screens (overview, arrears, payments, audit log, reports, two queued payments, a
  payment applied by hand, one corrected, two refunded, a student) and the two parent screens, each in the six
  combinations: 84 checks, no violations, no sideways scrolling. On phones, the payments list went from about
  9,900 px to 4,250 px and the audit log from about 11,300 px to 5,500 px with compact rows.
- The seven site pages in the six combinations: 42 checks, clean. Fixed on the way: the site's faint text
  measured 4.2:1 on paper and its amber 4.4:1 on its wash (both now use the app's checked colours); the
  wordmark link's name did not include its visible text; a label on the demo sign-in card was 4.48:1.

Earlier, also on 10 December 2026:

10 December 2026, against a local stack with the demo school and three weeks of M-Pesa payments:

- 14 screens, each in six combinations (light and dark at 1280 px and 390 px, 200% text, 200% zoom): 84
  checks, no axe-core violations and no sideways scrolling.
- Keyboard: every control reachable in a logical order with a visible focus ring; dialogs trap and return
  focus; a payment was applied and a parent signed in with the keyboard alone; the skip link lands on the main
  content.

A second review, by hand in a fresh browser, found more, all fixed and re-checked (84 checks clean again):

- After signing out, the demo's one-click sign-ins disappeared until the page was reloaded.
- Table captions wrapped one word per line once a table became cards.
- The "arrears by age" bars had tracks of different lengths, so they were not on one scale; each value now has
  its own column, and its own line on phones.
- The daily chart's dates shrank with the chart to about 5 px on phones; they are now page text at a fixed,
  readable size, with fewer of them on narrow screens.
- Phone numbers read as one long number; they are shown as +254 700 000 105 and still dial.
- Invoice numbers broke across lines, and empty cells showed as blank rows in cards.
- Filters had labels at different heights; long lists on phones took a screen per student (now one compact
  row each); the parent portal had a menu with one link (now none).

Found and fixed during the first check:

- The menu button showed on wide screens because a later rule outranked it.
- Tables scrolled sideways at 200% text: their switch to cards now follows each table's own width, in text
  units, instead of the window's.
- Balances in red carried "owed" by colour alone; the word is now shown.
- After asking for a sign-in code, focus fell to the page body; it now moves to the code field.
- Submit buttons were disabled until forms were complete, with faint text; they stay enabled and explain what
  is missing.
