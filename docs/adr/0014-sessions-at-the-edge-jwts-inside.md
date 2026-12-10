# 14. Sessions at the edge, short-lived JWTs inside

- Status: accepted
- Date: 2026-12-10

## Context

People sign in to Karo from a browser: bursars and school admins with email and password, parents with
their phone number and a one-time code. The bursar dashboard and parent portal are a single-page app
served from the same origin as the API (ADR 8). Behind the gateway, each service has to know who is
calling, in which role, and for which school, and has to enforce it itself.

Current guidance for browser apps (the IETF's "OAuth 2.0 for Browser-Based Applications") is to keep
tokens out of JavaScript entirely, using a backend-for-frontend that holds them server-side.

## Decision

- **The browser holds only a session cookie.** The gateway is the backend-for-frontend.
  - Sign-in is a JSON API (`/api/session/...`) that the single-page app calls.
  - The session lives in Redis (Spring Session), so the gateway stays stateless and restarts sign no one
    out.
  - The cookie is `HttpOnly`, `Secure` and `SameSite=Lax`.
  - State-changing requests carry a CSRF token from a readable cookie.
- **For every request it forwards, the gateway mints a JWT** describing the signed-in person: subject,
  role, school, display name, and for parents the verified phone number. It is RS256-signed and lives
  five minutes, with audience `karo-services`.
- **Every service is an OAuth2 resource server.** It validates the token's signature against the gateway's
  JWK set, plus its issuer, audience and expiry. It then enforces roles and scopes every query to the
  token's school. A request that bypassed the gateway would carry no valid token.
- **Spring Authorization Server, inside the gateway, owns the keys** and serves the standard endpoints
  (`/oauth2/jwks`, `/oauth2/token`, OpenID discovery). Machine clients, such as the payment simulator,
  use the client-credentials grant against it, and their tokens are validated by the same services the
  same way.
- The signing key comes from a deployment secret, so tokens survive restarts. Local development
  generates a throwaway key at start-up.

## Alternatives considered

- **Tokens in the browser** (the single-page app runs the authorization-code flow and stores access
  tokens). Common, but any cross-site scripting bug can then steal tokens. It is the pattern current
  guidance moves away from.
- **The gateway as an OAuth client of its own authorization server** (authorization-code flow against
  itself, then token relay). It is standards-shaped, but it adds redirects and a stored authorization for
  every sign-in, and gains nothing when the client and the server are the same process.
- **Plain session cookies all the way through.** Services would have to call back to the gateway or share
  the session store to learn who the caller is, coupling every service to the gateway's internals.
- **Keycloak.** Covered in ADR 4: too heavy for the memory budget, and parent phone sign-in would need a
  custom extension.

## Consequences

- The gateway is on the path of every authenticated request, which it is anyway as the only public entry
  point.
- Revoking a session takes effect at once at the gateway. A token already minted stays valid for up to
  five minutes, but only inside the private network.
- Services trust the gateway's key, not each other. Adding a service means configuring the JWK set URL,
  issuer and audience, and nothing more.
