# 12. The product website is a static Astro site

- Status: accepted
- Date: 2026-12-10

## Context

`karo.jeffgicharu.com` needs a public product site (the problem, how Karo works, engineering) and a
status page. It is the first thing visitors see, so it must load fast, read well on phones, and score
well on accessibility. The bursar dashboard and parent portal are a separate, interactive React
application.

## Decision

- The public site is built with **Astro** as static HTML, with TypeScript for the little client code it
  has (the theme switch and the status poller). It ships almost no JavaScript.
- The web app will be a React and TypeScript single-page app under `/app/`, built separately. Both are
  served by one unprivileged nginx container.
- Fonts are self-hosted from npm packages; nothing loads from third-party domains.
- No inline scripts or styles, so the Content-Security-Policy allows only `'self'`. The colour theme is
  applied by a tiny external script in `<head>`, before first paint.
- The visual language comes from the school exercise book and the cash book: warm paper, a red margin
  line, ink-blue text and monospaced figures. It works in light and dark.

## Alternatives considered

- **Putting the marketing pages in the React app.** One build, but a client-rendered page is slower to
  first paint and worse for search engines and link previews.
- **Next.js.** It would serve both, but it needs a Node server for its best features, which is memory the
  production budget does not have. Static output gives up most of what makes it worth choosing.

## Consequences

- Two front-end builds to maintain. They share design tokens by convention.
- Content changes need a deploy, which is acceptable for a product site.
