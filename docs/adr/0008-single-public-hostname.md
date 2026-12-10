# 8. A single public hostname, routed by path

- Status: accepted
- Date: 2026-12-10

## Context

Karo has a product website, a web app (bursar dashboard and parent portal), an API, API
documentation and a status page. The natural layout would be subdomains such as `app.`, `api.` and
`docs.karo.jeffgicharu.com`.

The domain sits behind Cloudflare. Cloudflare's free Universal SSL certificate covers the apex and
first-level subdomains (`*.jeffgicharu.com`). It does not cover second-level names such as
`app.karo.jeffgicharu.com`; those need a paid Advanced Certificate Manager subscription.

## Decision

Everything is served from `karo.jeffgicharu.com`, routed by path:

| Path | Served by |
|---|---|
| `/` | Product website (static) |
| `/app/` | Bursar dashboard and parent portal (React single-page app) |
| `/api/` | Gateway: REST, GraphQL and payment callbacks |
| `/oauth2/`, `/.well-known/` | Gateway: token issuing and keys |
| `/docs/` | API documentation (OpenAPI and the GraphQL explorer) |
| `/status` | Status page |

The host's nginx sends `/api/`, `/oauth2/` and `/.well-known/` to the gateway, and everything else to
the web container. Only those two are published, both on `127.0.0.1`.

## Alternatives considered

- **Second-level subdomains.** These need a paid certificate, or turning off Cloudflare's proxy,
  which would expose the origin and lose its protection.
- **First-level names such as `karo-app.jeffgicharu.com`.** These work with the free certificate,
  but scatter the product across unrelated-looking hostnames.

## Consequences

- The browser sees one origin, so the web app needs no CORS rules and its cookies stay first-party.
- The single-page app is built with `/app/` as its base path.
- Payment callbacks share the hostname with the website. Cloudflare's bot protection must skip the
  exact callback paths, or Safaricom's servers can be challenged.
