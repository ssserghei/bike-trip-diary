# Rucksaga mailbox

Keeps sealed letters of parties until every phone has taken them (7 days). Runs on Cloudflare Workers, free plan:
one Durable Object with SQLite per party, nothing to create by hand.

- Cloudflare: Workers & Pages → Create application → GitHub → this repository, root directory `server`, name `rucksaga`.
  Every push to `main` that touches `server/` is deployed by Cloudflare.
  Do not put `[skip ci]` in the message: Cloudflare obeys it too. The app is not built for changes in `server/` alone.
- The download button leads to https://ssserghei.github.io/velo-live/app/, a new build has to be put there as well.
- Locally: `npm ci`, `npm run dev`, then `npm test` in another window.

It sees random ids, sizes, times and network addresses. Names, texts, photos and places are encrypted on the phones.
