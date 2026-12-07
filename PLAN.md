# SMP Core Plugin — Plan

One custom Paper plugin (`SMPCore`) that covers economy, the shop, the auction house, coinflip, skills, stackable spawners and the scoreboard. Target: Paper 26.3, Java 25, Gradle (Kotlin DSL), SQLite storage (can switch to MySQL later).

---

## 1. The core loop

```
 Grind (mine, fight, farm, fall...)
   │  earns skill XP  ──────────────► Skills level up → you grind faster / survive better
   │  earns materials
   ▼
 /sell materials (low price, diminishing) ──► Money
   ▲                                            │
   │                                            ▼
 Spawner farms produce drops  ◄──── /shop spawners (expensive), or buy them on /ah
   │                                            │
   └── more spawners stacked = more income      ▼
                                   /shop materials (skip the grind)
                                   /ah (sell to anyone) · /trade (direct swaps)
                                   /coinflip (risk money)
                                   Leaderboard rank (status)
```

- **Money sources:** `/sell`, spawner farm output (sold through `/sell`), selling to players on `/ah`, winning coinflips.
- **Money sinks (stops inflation):** `/shop` purchases, the gap between buy and sell prices, AH listing fee and sales tax, coinflip tax, spawner prices (steeply more expensive per spawner).
- **Long-term goals:** max skills, a big stacked-spawner base, the #1 leaderboard spot.

---

## 2. Economy

- One currency, Vault provider (so other plugins such as LuckPerms-prefix or chat plugins can read balances).
- Commands: `/bal [player]`, `/pay <player> <amount>`, `/baltop`, admin `/eco give|take|set`.
- Every change of money goes through one `EconomyService` that writes to the database and the audit log. Nothing else touches balances directly.
- Starting balance configurable (e.g. $500).

---

## 3. `/shop` — buy

- GUI split into categories like the creative menu:
  Building Blocks · Colored Blocks · Natural · Ores & Minerals · Farming & Food · Mob Drops · Redstone · Tools & Combat · Brewing · Nether · End · **Spawners** · Misc.
- Category page → item page → quantity picker (1 / 16 / 32 / 64 / custom).
- All items and prices live in `shop.yml` so you can rebalance without code changes.
- **Fair-price method:** every item gets a *base value* derived from how hard it is to get:
  - raw tier (dirt $0.5, cobble $1, iron ingot $15, diamond $120, netherite scrap $900…),
  - crafted items = sum of their ingredients + a small crafting markup (computed automatically from recipes, so a diamond block always equals 9 diamonds plus markup — no arbitrage).
- Buy price = base value. Items that would break progression (elytra, beacons, dragon egg, etc.) are simply not sold.

## 4. `/sell` — sell

- `/sell` opens a GUI you drop items into; `/sell hand` and `/sell all` as shortcuts.
- **Sell price starts at ~35% of the buy price**, so buying and selling back always loses money.
- **Diminishing returns, per player, per item:**
  - Every unit sold adds to a "fatigue" counter for that item.
  - Price multiplier = `max(floor, 1 / (1 + fatigue / k))` — e.g. after selling 2,000 cobble in a short time you get much less per block, with a floor of ~10%.
  - Fatigue decays over time (e.g. halves every 6 hours), so normal play is never punished — only spamming one item.
  - The GUI shows the current price and the multiplier, so players know when to switch items.
- Unsellable: renamed/enchanted items, shulkers with contents, anything flagged in config.

---

## 5. `/ah` — auction house

- `/ah` opens the market GUI: paged listings, sort (newest, cheapest, most expensive), category filter, search.
- **Your own head in the GUI** → your listings: active, sold (claim money), expired (claim item back).
- `/ah list <price>` → lists the item in hand at a fixed price.
  - Item is removed from your inventory immediately (escrow).
  - Listing fee (e.g. 2% of price, min $5) charged up front — stops spam listings.
  - Sales tax (e.g. 5%) taken when it sells.
  - Listing lasts 48h, then expires into your "claim" tab.
  - Max listings per player (e.g. 10, permission-based for ranks).
- **Safety:** purchases are locked per listing so two people can't buy the same item; you cannot buy your own listing; money for offline sellers waits in their claim tab; items are stored as full serialized data (enchants, names, NBT all kept).
- Optional later: true bidding auctions with anti-snipe (timer extends when someone bids in the final 30s). Plan is fixed-price first since that's what `/ah list [price]` describes.

---

## 6. `/trade` — direct player-to-player trade

- `/trade <player>` sends a request; the target gets a clickable **[Accept] [Deny]** chat message (or `/trade accept|deny <player>`). Requests expire after 30s. `/trade toggle` blocks incoming requests.
- Both players must be online, in the same world and within a configurable distance (e.g. 15 blocks; set to 0 to allow trading anywhere).
- **Trade GUI** (double-chest size, split down the middle):
  - Left half = your offer, right half = their offer (read-only for you).
  - Money buttons on each side: +$100 / +$1k / +$10k / custom amount, and a clear button. Offered money is shown as a gold item with the amount.
  - Each side has a **Ready** button (red → green).
- **Anti-scam rules:**
  - When both sides are ready, a 3–5 second countdown starts. *Any* change to either offer (items or money) un-readies both players and cancels the countdown.
  - The item that just changed is briefly highlighted, so a last-second swap is obvious.
  - Hovering an offered item shows its full details (enchants, durability, shulker contents preview).
- **Finishing the swap** happens in one step on the server: re-check both players still have the offered money and are online, check both have room for what they receive, then move items and money together. If anything fails, nothing moves and both get their items back.
- **Cancel = everything returned:** closing the GUI, `/trade cancel`, logging out, dying, teleporting or moving too far all cancel the trade and return the offered items to their owners. On a server crash, offered items are saved to the database first so they're returned on next join.
- No tax by default (it's a straight swap); optional small money-transfer tax in config if `/trade` starts replacing `/ah` as a way to dodge AH tax.
- Every completed trade is written to the audit log with both full item lists and amounts — needed for scam reports.

---

## 7. `/coinflip`

- `/coinflip <amount>` → creates an open flip; the money is taken and held right away.
- `/coinflip` opens a GUI of open flips; clicking one matches the bet (money taken), a short spinning-head animation plays, server picks the winner with a secure random.
- Winner gets both bets minus a small tax (e.g. 5%) — a money sink.
- Open flips can be cancelled for a full refund; they auto-refund after 10 min or on server shutdown.
- Min/max bet configurable. Stats tracked (wins, losses, total wagered) for an optional coinflip leaderboard.

---

## 8. Scoreboard & leaderboard

- Right-side sidebar scoreboard (per player, no flicker, updated every second or on change):
  ```
   ✦ SERVER NAME ✦
   Name:    Steve
   Money:   $12,450
   Biome:   Dark Forest
   Rank:    #4
   ─────────────
   play.yourserver.net
  ```
- Rank = position by balance (cached, recalculated every 30s so it doesn't hit the database constantly).
- `/baltop` and `/lb` GUI showing the top 10 with player heads. Optional hologram leaderboard at spawn later.
- `/sb toggle` to hide it.

---

## 9. Skills (XP / level based, slow grind)

Each skill: levels 1–100, XP curve grows per level (`xpNeeded = 100 * level^1.6`), action-bar popup when you gain XP, title + sound on level up. `/skills` opens a GUI with progress bars and the current bonuses.

| Skill | How you gain XP | Bonus (scales with level) |
|---|---|---|
| **Acrobatics** | Taking fall damage (XP ∝ damage, no XP for deaths or repeated same-spot falls) | Up to −50% fall damage; small chance to roll and take none |
| **Brawler** (punching) | Hitting mobs/players with an empty hand | Fists do up to +6 damage |
| **Mining** | Breaking ores and stone (natural blocks only) | Chance of extra ore drops, up to the equivalent of Fortune III (stacks with real Fortune, capped) |
| **Woodcutting** | Chopping natural logs | Chance of double logs; at high level, small chance to fell the whole tree |
| **Farming** | Harvesting fully grown crops | Extra crop drops; auto-replant at high level |
| **Combat** | Killing mobs with weapons | + weapon damage % |
| **Archery** | Bow/crossbow hits | + arrow damage, chance to not consume arrow |
| **Fishing** | Catching fish | Better loot chance, faster bite |
| **Excavation** | Digging dirt/sand/gravel | Chance of rare finds |
| **Endurance** | Sprinting / taking damage and surviving | Small max health increase (+1 heart per 25 levels) |

**Anti-abuse (important or people AFK-farm skills):**
- Placed blocks are tracked and give no mining/woodcutting XP or bonus drops.
- Mobs from spawners give reduced combat XP.
- Fall-damage XP has a cooldown and needs real damage.
- Per-skill XP cap per minute.

All numbers in `skills.yml`.

---

## 10. Spawners

- Sold in the `/shop` Spawners category (and tradeable on `/ah`). Price scales with mob value: Pig/Cow cheap → Zombie/Skeleton → Blaze/Iron Golem expensive.
- **Stacking:** place a spawner of the *same type* next to (touching) an existing one and it merges into it — the stack count goes up by one, and only one spawner block remains. A floating name shows `Zombie Spawner x5`.
  - A stack of N spawns N× the mobs per cycle (as stacked mobs or extra spawns, configurable), so one compact farm scales with investment.
  - Max stack size configurable (e.g. 64), permission bonuses possible.
  - Shift + break with an empty hand pops one spawner off the stack; Silk Touch needed to pick up (or always pickup, configurable).
- **Mob stacking** (recommended to keep lag down): spawned mobs of the same type near each other merge into one entity with a count; kill one at a time, or a full stack drops all at once in a grinder.
- Natural dungeon spawners can be mined with Silk Touch (configurable) — gives exploring a payoff.
- Price ramps per spawner a player already owns? Optional — a second money sink if spawner income gets too high.

---

## 11. Technical structure

```
SMPCore/
 ├─ core/        plugin main, config loader, database (SQLite, single writer thread)
 ├─ economy/     EconomyService, Vault hook, /bal /pay /baltop /eco, audit log
 ├─ shop/        categories, price table + recipe-based pricing, /shop GUI, /sell + fatigue
 ├─ auction/     listings, escrow, claims, /ah GUI + /ah list
 ├─ trade/       requests, trade session + GUI, ready/countdown, atomic swap
 ├─ coinflip/    bets, escrow, animation, stats
 ├─ skills/      skill registry, XP curve, listeners per skill, placed-block tracker, /skills GUI
 ├─ spawners/    stacked spawner data, merge/break logic, mob stacking
 ├─ scoreboard/  sidebar, rank cache, /lb
 └─ gui/         small shared GUI framework (paged menus, buttons, confirm dialogs)
```

- All database writes off the main thread; balances cached in memory and flushed regularly + on quit/shutdown.
- Every money/item change written to a `transactions` table (who, what, amount, time) for scam reports and rollback.
- Configs: `config.yml`, `shop.yml`, `skills.yml`, `spawners.yml`, `messages.yml` (MiniMessage colours).
- Dependencies: Paper API, Vault (soft), PlaceholderAPI (soft — exposes `%smp_balance%`, `%smp_rank%`, skill levels for other plugins).

---

## 12. Build order

| Phase | Delivers | Playable result |
|---|---|---|
| **1. Foundation** | Gradle project, database, economy, Vault, `/bal /pay /baltop /eco` | Money exists |
| **2. Shop + Sell** | GUI framework, categories, price table, `/shop`, `/sell` with diminishing returns | The basic loop works |
| **3. Scoreboard** | Sidebar with name/money/biome/rank, `/lb` | Visible progress |
| **4. Auction house** | `/ah`, `/ah list`, own-listings head, claims, fees/tax | Player trading |
| **5. Trade** | `/trade` requests, split GUI, items + money, ready countdown, cancel/return safety | Direct player trades |
| **6. Coinflip** | Bets, escrow, GUI, tax, stats | Gambling sink |
| **7. Skills** | All skills, XP curves, anti-abuse, `/skills` | Long-term grind |
| **8. Spawners** | Shop spawners, stacking, mob stacking | Income farms |
| **9. Balance pass** | Tune prices, sell floors, taxes, XP curves after a test with real players. First pass done without player data (skill XP rates, boss bar totals, endurance AFK causes, excavation finds, spawner prices); re-tune from real numbers | Stable economy |

Each phase ends with a jar you can drop into `plugins/` and test.

---

## 13. Decisions still needed

1. Server name / colour theme for the scoreboard and GUIs.
2. AH: fixed price only (as described), or also real bidding auctions later?
3. Spawner pickup: Silk Touch only, or always?
4. Mob stacking on or off?
5. Should skills reset on death? (Plan assumes **no**.)
7. `/trade`: distance limit, or allow trading from anywhere on the server?
6. Any items that must never be in `/shop` beyond the obvious (elytra, beacon, totems, shulker shells…)?

---

## 14. Land claims (`claims/`)

Our own claim system, so protection, the economy and spawners work together. Claims are **whole chunks**: one map lookup per event, easy for players to picture, and simple to show on a map.

### Getting land
- `/claim` opens a **chunk map GUI**: a 9×5 grid of the chunks around you. Wild chunks are gray glass, your chunks orange, trusted chunks light orange, other players' chunks red. Click a wild chunk next to land you own to buy it; click your own chunk to unclaim it.
- `/claim` while standing in a wild chunk with no claims yet starts your first claim right there (one click, no GUI needed).
- **Price:** the first few chunks are free (e.g. 4), then each chunk costs more than the last (e.g. `$2,000 × 1.08^owned`). This is a money sink that grows with the base. Unclaiming refunds a share (e.g. 50%). Every purchase and refund goes through `EconomyService` and the audit log.
- Claims must touch each other (one connected area per player, or a small limit of separate areas) so nobody claims a checkerboard across the map.
- Configurable buffer: no claiming within N chunks of spawn or of someone else's claim unless you're trusted there.

### Trust
- `/claim trust <player>` / `/claim untrust <player>` and a trust list in the GUI. Trust applies to **all** your chunks.
- Two levels: **member** (build, break, containers, redstone, animals) and **visitor** (doors, buttons, levers and pressure plates only). Everyone else can only walk through.
- Admin: `smpcore.claims.bypass` to build anywhere; `/claim admin delete` to remove a claim; a **server claim** owned by no player protects spawn.

### What's protected inside a claim (from non-trusted players)
- Breaking and placing blocks, buckets, and changing signs.
- Opening containers (chests, barrels, shulker boxes, hoppers, furnaces), item frames, armour stands, lecterns and brewing stands.
- Hurting animals, villagers and pets. Hostile mobs can still be killed, so nobody can hide a creeper in a claim.
- Stacked spawners: only members can pop spawners off a stack. This is the main reason claims matter on this server.
- **Border edge cases** (where most claim plugins fail): pistons pushing or pulling across a claim edge, water and lava flowing in from outside, fire spreading in, explosions (TNT, creepers, withers, beds and respawn anchors) breaking claimed blocks, hoppers or hopper minecarts pulling from claimed containers, and dispensers placing liquids across the edge.
- PvP inside claims: off by default (configurable).

### Feedback
- Action bar on crossing a border: "Entering <owner>'s land" or "Entering the wild".
- `/claim show` draws particle borders around nearby claim edges for 10 seconds, rendered only for that player.
- A clear red message when an action is blocked, rate-limited so mining against a wall doesn't spam chat.

### Interplay with other features
- `/rtp` skips claimed chunks.
- `/sethome` and `/pwarp create` in someone else's claim need member trust. Visiting a warp inside a claim is fine.
- The scoreboard shows the claim you're standing in.
- Skills: blocks broken in claims still give XP to the owner and members as normal.

### Expiry
- Claims of players offline for longer than a set number of days (e.g. 45) expire and the land becomes wild. There's no refund. Containers stay as they are, so abandoned bases are lootable.
- Admins see an "expires in" line in `/claim admin info`.

### Technical
- Table `claims(world, chunk_x, chunk_z, owner, claimed_at)` and `claim_trust(owner, member, level)`. Everything is loaded into memory at startup in a `Map<Long, UUID>` per world, keyed by chunk key. Protection checks never touch the database; writes are queued on the DB thread.
- One listener class per kind of event (blocks, containers, entities, border cases). Each check is "owner of this chunk, and is the player trusted?".
- Tests: the price curve, the refund, the "must touch your land" rule, trust levels and expiry. None of these need Bukkit.

### Build order
1. Store, pricing, `/claim` (buy where you stand), trust commands, block break/place and container protection.
2. The chunk map GUI, enter/leave messages and `/claim show`.
3. Border edge cases (pistons, liquids, fire, explosions, hoppers) and entity protection.
4. The server claim for spawn, admin commands, expiry, and the `/rtp` and `/sethome` interplay.

### Decisions still needed
1. Free chunks, the base price and the growth rate per chunk.
2. Refund share on unclaim.
3. One connected area per player, or a few separate areas?
4. PvP in claims on or off?
5. Expiry: how many days offline?
6. Team claims (shared land with a co-owner), or keep it to trust only?
