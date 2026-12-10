# 1. Record architecture decisions

- Status: accepted
- Date: 2026-12-10

## Context

Karo is a distributed system with choices that are expensive to reverse: service boundaries, the
messaging backbone and data ownership. People reading the code later, including new team members and
reviewers, need to know why things are the way they are, not just what they are.

## Decision

We keep Architecture Decision Records in `docs/adr/`, one Markdown file per decision, numbered in
order. Each record states its context, the decision, the alternatives we considered and the
consequences, good and bad.

A record is never rewritten once accepted. If a decision changes, a new record supersedes it, and
the old record's status points to the new one.

## Consequences

- The reasoning behind the design lives next to the code and is reviewed in the same pull requests.
- Writing a record forces us to name the alternatives, which catches weak decisions early.
- There is a small, ongoing cost to keeping the records current.
