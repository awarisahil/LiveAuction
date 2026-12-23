# BoltBid — Live Auction Platform

A full-featured real-time auction platform: WebSocket-powered live bidding,
accounts with roles (buyer / seller / admin), seller listings with Buy It Now
and scheduled starts, proxy (max-bid) bidding, anti-sniping, wallet payments
with automatic payouts, ratings, notifications, and an admin console.

- **Backend:** Spring Boot 3 (Java 17), JWT auth, Spring WebSocket/STOMP, Spring Data Redis (Lua scripts)
- **Frontend:** React 18 + Vite + React Router, STOMP over SockJS, dark/light themes
- **Infra:** Docker Compose (Redis + backend + frontend)

## Quick start

```bash
docker compose up --build
```

Open **http://localhost:3000**. Local dev instead:

```bash
docker run -d -p 6379:6379 redis:7-alpine
cd backend && mvn spring-boot:run      # http://localhost:8080
cd frontend && npm install && npm run dev   # http://localhost:5173
```

### Demo accounts (seeded)

| Role | Email | Password | Wallet |
| --- | --- | --- | --- |
| Buyer | buyer@demo.com | buyer123 | $50,000 |
| Seller | seller@demo.com | seller123 | — (earns from sales) |
| Admin | admin@demo.com | admin123 | — |

Reseed anytime: `redis-cli flushall` then restart the backend.

## Feature map

**Accounts & trust** — JWT sessions, BCrypt passwords, buyer/seller roles,
ban/unban, role management, sellers can't bid on their own listings.

**Selling** — category, description, start price, min increment, duration
(1 min – 7 days), photo emoji or image URL, optional **Buy It Now** price,
optional **scheduled start** (goes live automatically). Seller tools:
deadline extension, relisting unsold items.

**Bidding** — one atomic Lua script per bid: status/deadline checks,
minimum increment, anti-sniping (last-30s bids extend 30s), history,
idempotency, and **proxy wars** (max-bid ceilings auto-counter each other).
Bid retraction while not leading and >60s remain.

**Discovery** — text search with autocomplete suggestions, category filters,
price range, sorting (ending / newest / bids / price), "ending soon",
"trending" and "new listings" feeds, similar-auction rows.

**Wallet** — instant demo deposits, withdrawal, full transaction ledger,
atomic settlement (buyer debit, 95% seller payout, 5% platform fee), admin
refunds.

**Social** — public profiles with stats, seller ratings & reviews (only
verified buyers can rate), follow sellers, achievement badges, per-auction
buyer-to-seller Q&A.

**Notifications** — inbox with unread badge (outbid, ending soon, won, sold,
questions answered, ratings), per-category preference toggles.

**Admin console** — stats, live activity feed, user management, auction
cancel/refund, platform config (fee, anti-snipe window, wallet cap).

**Realtime** — per-auction STOMP topics push bids and lifecycle events;
Redis pub/sub bridge with instance-id dedup scales WebSocket fan-out across
stateless replicas.

## HTTP API overview

Auth: `POST /api/auth/register` · `POST /api/auth/login`

Auctions: `GET /api/auctions?q=&category=&sort=&minCents=&maxCents=` ·
`GET /api/auctions/{id}` (includes Q&A) · `POST /api/auctions` (SELLER) ·
`POST /api/auctions/{id}/bids` (`{amountCents, maxAmountCents?}`, idem key) ·
`POST /api/auctions/{id}/bids/{bidId}/retract` ·
`POST /api/auctions/{id}/buy-now` (idem key) ·
`POST /api/auctions/{id}/extend` · `POST /api/auctions/{id}/relist?durationMinutes=` ·
`POST /api/auctions/{id}/questions` + `/{questionId}/answer` ·
`POST /api/auctions/{id}/payments` (winner, idem key)

Me: `GET/PATCH /api/me` · wallet `deposit` / `withdraw` / `transactions` ·
`bids` · `winnings` · `listings` · `payments` · `watchlist` (GET/PUT/DELETE) ·
`notifications` (+ `unread-count`, `read-all`) · `following` (+`/api/me/follow/{id}`) ·
`badges` · `settings` (GET/PUT)

Users: `GET /api/users/{id}` · `GET/POST /api/users/{id}/ratings` ·
`GET /api/users/{id}/followers`

Discovery: `GET /api/discovery/ending|trending|newest` · `GET /api/categories` ·
`GET /api/search/suggest?q=` · `GET /api/platform/summary` · `GET /api/health`

Admin: `stats` · `activity` · `platform` · `users` (+ `GET /users/{id}`) ·
`PATCH /users/{id}` · `auctions` · `POST /auctions/{id}/cancel|refund`

## Architecture

Integrity invariants run as atomic Lua scripts: `place_bid.lua` (bidding +
proxy resolution), `buy_now.lua` (instant purchase), `pay.lua` (settlement +
ledger), `refund.lua` (reversal), `claim_end.lua` + `set_status.lua`
(lifecycle). All writes are idempotency-keyed; reads merge the catalog JSON
with the hot-state hash.

## v4 additions

Profiles redesigned (cover header, avatar ring, level/XP bar, stat cards,
badges, 12 sections including seller dashboard, security center with password
change + demo email verification + data export, blocked-users manager,
feedback form). Order tracking with a live shipment timeline
(PAID → SHIPPED → IN_TRANSIT → DELIVERED, buyer can confirm delivery).
Seller blocking enforced at bid time. Listing reports with an admin review
feed. Site-wide announcement banner (admin-controlled). Leaderboards, search
facets with live counts, watchers count per auction, price-history sparkline,
share-link copy, demo password reset.

## Development status

- Backend unit tests: bid/payment outcomes, idempotent replay, trust guards.
- Full lifecycle smoke-tested end-to-end (list → bid → proxy war → close →
  wallet settle → payout → rating).

Next steps: email verification, real image uploads, Stripe payouts, saved
searches, load testing.
