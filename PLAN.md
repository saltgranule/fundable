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
- Commands: `/bal [player]`, `/pay <player> <amount>`, `/baltop`, admin `/admin eco give|take|set`.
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
- Unsellable: gear from a villager or wandering trader (`shop/VillagerTrades` marks trade results with durability; crafting with marked gear marks the result), since cured villagers sell iron armour worth ~$30 for 1 emerald. Villager emeralds stay sellable even though many villager inputs cost $2-13 in /shop per emerald (11 glass panes: $2.31) and an emerald sells for $14: restocks (12 uses, 2 a day) cap a 30-villager hall at ~720 emeralds, ~$9K a day, with emeralds at ~91%. Also raw gold was $15 while a gold ingot (from $6 nether gold ore) was $6.30, so smelting raw gold lost 58%: raw gold is now $6, gold ore $7.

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
- **Crash safety (`core/ItemEscrow`, shared with the `/sell` menu):** the escrow table and the player's data file are written in the order that can only duplicate, never lose: items going into a menu hit the escrow first and then `saveData()`; items going back to the player are saved in the player file first. The gap is milliseconds instead of the minutes between autosaves.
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

> Being reworked to play like mcMMO: see §20. The table below is the current (pre-rework) system.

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
- **Balance pass** (modelled, no player data yet; ~430 mobs/h, the shared market's drop and 4 h recovery). Prices were ~5x an hour's drops at normal price, so the first spawner of a type paid back in 5-8 h and one of each (no evoker, $117K) made ~$13K/h AFK against ~$4.8K/h for max-level mining. Now each costs ~8 h of its own market-adjusted income (one of each: ~$130K for ~$14K/h, so it grows slower than before only for stacks), and at least 5x an hour's drops at normal price, since a spawner whose item sits at the 10% floor earns linearly: an evoker floors totems alone, so it stays ~$390K (~42 h for the first, ~50 h for each one after). x64 stacks pay back in ~20-70 h. Zombies, pillagers and zombified piglins stay at $1,000 for XP.

---

## 11. Technical structure

```
SMPCore/
 ├─ core/        plugin main, config loader, database (SQLite, single writer thread)
 ├─ admin/       /admin: one command for every admin tool; features add their areas
 ├─ economy/     EconomyService, Vault hook, /bal /pay /baltop, audit log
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
| **1. Foundation** | Gradle project, database, economy, Vault, `/bal /pay /baltop /eco` (now `/admin eco`) | Money exists |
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

1. ~~Server name / colour theme~~ Decided: salt's smp, pastel orange and whites.
2. AH: fixed price only (as described), or also real bidding auctions later?
3. Spawner pickup: Silk Touch only, or always?
4. ~~Mob stacking on or off?~~ Decided: on, for spawner mobs.
5. Should skills reset on death? (Plan assumes **no**.)
7. `/trade`: distance limit, or allow trading from anywhere on the server?
6. Any items that must never be in `/shop` beyond the obvious (elytra, beacon, totems, shulker shells…)?

---

## 14. Land claims (`claims/`)

Our own claim system, so protection, the economy and spawners work together. Claims are made of **whole chunks**: one map lookup per event, easy for players to picture, and simple to show on a map.

### Claims and the chunk balance
- Each player has up to **3 claims**. A claim is one connected area of chunks, so a player can have a main base, a public farm and an outpost.
- All of a player's claims draw from one **chunk balance**. Everyone starts with **5 free chunks**. Example: with 5 chunks and 2 claims, a player can put 3 in one claim and 2 in the other.
- **More chunks** are bought with money in `/claim`. Each extra chunk costs more than the last (e.g. `$2,000 × 1.08^extra chunks bought`). This is a money sink that grows with the base. Every purchase goes through `EconomyService` and the audit log.
- **Unclaiming** a chunk puts it back into the balance. No money is refunded, and the chunk can be spent again anywhere.
- A new chunk must touch the claim it's added to. Placing a chunk away from your claims starts a new claim, if you have fewer than 3.
- No claiming within N chunks of spawn (config).
- Claims can't touch another player's claim (config `buffer-chunks`, default 1), unless you're a member there.

### Map GUI
- `/claim` opens a **chunk map**: a 9×5 grid of the chunks around you, with your position marked.
  - **Green:** your own chunks.
  - **Orange:** chunks of claims you're a member of.
  - **Red:** other players' chunks.
  - **Gray:** the wild.
- Click a wild chunk to claim it, and click your own chunk to unclaim it. Each chunk's lore says which claim it belongs to, and the balance is shown in a corner.
- Other buttons:
  - **Buy more chunks:** shows the next price.
  - **My claims:** lists up to 3 claims, each with a name, chunk count and location, and opens that claim's **settings**.
- Typing `/claim` in a wild chunk when you have no claims claims that chunk straight away, with no GUI needed.

### Roles (per claim, like Discord)
Every claim has three roles. Each one has the permissions of the roles below it, plus its own.

| Role | Who | Default permissions |
|---|---|---|
| **Owner** | The claim's creator | Everything, always. The only role that can change settings, promote, demote or remove people. |
| **Member** | Players the owner adds | Everything except settings: break and place, containers, redstone, doors, animals, spawner mobs, sethome. |
| **Visitor** | Everyone else | Doors and buttons only. |

- The owner can turn each permission on or off for **Member** and **Visitor** separately in the claim's settings GUI. A public farm is just a claim whose Visitor role has **Kill spawner mobs** and **Buttons and pressure plates** turned on, while chests and blocks stay locked.
- The members list is in the settings GUI. Players can be added with `/claim add <player>`, and the owner can promote, demote or remove them from there. Members can't change anyone's role.
- Toggleable permissions:
  - Break blocks, place blocks.
  - Open containers.
  - Use doors, trapdoors and gates.
  - Use buttons, levers and pressure plates.
  - Use crafting tables, anvils and enchanting tables.
  - Hurt animals and villagers.
  - **Kill spawner mobs** (taking spawners off a stack needs Break blocks).
  - Set homes and player warps here.
- Claim-wide toggles (not per role, all off by default): **PvP**, explosions, fire spread, mob griefing (endermen, zombies breaking doors).
- Admins with `smpcore.claims.bypass` can build anywhere. `smpcore.admin` (op) gives `/admin claim spawn [radius] | unclaim | delete | settings | info`. The **server claim** (`/claim admin spawn`) protects spawn, with no chunk balance or claim limit.

### What's protected
For each action, the player's role in that claim needs the matching permission:
- Blocks: breaking and placing, buckets, signs, and trampling crops.
- Containers: chests, barrels, shulker boxes, hoppers, furnaces, brewing stands, lecterns, item frames and armour stands.
- **Spawners and spawner mobs:** stacked spawners can't be mined or popped. Mobs from spawners (including stacked mobs) can't be hurt without the **Kill spawner mobs** permission, so nobody can drain someone's farm. Natural hostile mobs can always be killed, so nobody can hide a creeper in a claim.
- Animals, villagers and pets.
- **Border edge cases** (where most claim plugins fail):
  - pistons pushing or pulling across a claim edge
  - water and lava flowing in from outside, and fire spreading in
  - explosions (TNT, creepers, withers, beds and respawn anchors) breaking claimed blocks
  - hoppers or hopper minecarts pulling from claimed containers
  - dispensers placing liquids across the edge
  - projectiles from outside hitting protected mobs and blocks

### Feedback
- `/claim show` toggles particle outlines of nearby claims (green yours, orange member, red others) until run again or the player leaves.
- Owners can colour a claim with one of the 16 dyes (pastel versions, so they read on the dark sidebar). `<claim>` on the scoreboard and tab list uses that colour.
- Action bar on crossing a border: "Entering <claim name> (<owner>)" or "Entering the wild".
- `/claim show` draws particle borders around nearby claim edges for 10 seconds, rendered only for that player.
- A clear red message when an action is blocked, rate-limited so mining against a wall doesn't spam chat.

### Interplay with other features
- `/rtp` skips claimed chunks.
- `/sethome` and `/pwarp create` in someone else's claim need the **Set homes and player warps** permission. Visiting a warp inside a claim is fine, so public farms can have a warp.
- **Done.** The scoreboard shows the claim you're standing in (`<claim>`, the Claim line; a coloured claim swaps the sidebar's orange accents for its colour and a paler shade, whites stay).

### Expiry
- If the owner is offline for **30 real days**, all their claims expire and the land becomes wild. Their chunk balance and bought chunks stay with them, so they can reclaim when they're back.
- Containers stay as they are, so abandoned bases are lootable.
- Admins see an "expires in" line in `/admin claim info`.

### Technical
- Tables:
  - `claims(id, owner, name, settings)`
  - `claim_chunks(world, chunk_x, chunk_z, claim_id)`
  - `claim_members(claim, player)` (owner is on the claim; everyone else is a visitor)
  - `claim_balance(owner, bought)` (free chunks come from config)
- Settings are a bitmask per role, plus the claim-wide flags.
- Everything is loaded into memory at startup in a `Map<Long, Claim>` per world, keyed by chunk key. Protection checks never touch the database; writes are queued on the DB thread.
- One listener class per kind of event (blocks, containers, entities, border cases). Each check asks one thing: does the player's role in this chunk's claim allow this action?
- Spawner mobs are recognised by Paper's `Entity#fromMobSpawner()`, which covers stacked and vanilla spawner mobs.
- Tests that need no Bukkit:
  - the chunk balance (spend, unclaim, buy, never below 0)
  - the 3-claim limit and the touching rule
  - role permission checks
  - the price curve
  - expiry

### Build order
1. **Done.** Store, chunk balance, `/claim` (claim where you stand), roles with default permissions, block and container protection.
2. **Done.** The chunk map GUI, buying chunks, the claim settings GUI (permission toggles, members, PvP and the other flags), enter/leave messages and `/claim show`.
3. **Done.** Spawner mob and entity protection, then the border edge cases (pistons, liquids, fire, explosions, hoppers, projectiles).
4. **Done.** The server claim for spawn, admin commands, expiry, and the `/rtp`, `/sethome` and `/pwarp` interplay.

### Decided
- 5 free chunks. Unclaiming returns the chunk to the balance.
- Up to 3 claims per player, sharing one chunk balance.
- PvP and the other claim-wide flags are toggled by the owner in the claim's settings GUI.
- Claims expire after 30 real days offline.
- Roles are Owner, Member and Visitor, with toggleable permissions per claim. Public farms work through the Visitor role.

### Still open
- The price for extra chunks: base price and growth per chunk.
- The spawn no-claim radius and the buffer between claims.

---

## 15. Kits (`kits/`)

Kits are sets of overpowered gear bought with money in `/kits`. They are meant to be status items: few exist, they cost a lot, and they're stronger than anything vanilla allows. They pull money out of the economy at the top end, where daily rewards and quests don't reach.

### What a kit is
- A kit is a full loadout in `kits.yml` (armour set, sword, pickaxe, axe and one or two extras; gear only, no food, torches or other supplies): material, display name, lore, and enchantments that **may go past vanilla caps** (applied with `addUnsafeEnchantment`). Each kit has a **tier** (Rare, Epic or Legendary) and a price. Roster: see "Kit roster" below.
- **Kits are named after the vanilla trim materials** (Amethyst, Copper, Diamond, Emerald, Gold, Iron, Lapis, Quartz, Redstone; not Netherite or Resin) and use that material's colours.
- **Armour trims:** each kit's armour has one trim (`trim:` in `kits.yml`) in its own material. Patterns: Iron rib, Lapis sentry, Gold shaper, Diamond tide, Emerald wild, Copper snout, Redstone vex, Amethyst spire, Quartz silence.
- **Every kit has its own pieces**, named after the kit and the item: "Lapis Chestplate", "Lapis Sword". No kit is built from another kit's gear.
- **The kit's icon is its trim material** (Iron Ingot, Lapis Lazuli...) with a glint.
- **Names are bold gradients**, one soft pastel gradient per kit in shades of a single colour, on the kit's icon and on every piece (`<bold><gradient:#b9c9da:#e6eef6>Knight Sword`). Kit item names are the one place outside the UI palette, because they're items, not menus.
- **Every kit is netherite.** Tiers differ by enchantments and copies, and every piece is at least as good as the same piece in the kit below, Iron to Quartz (lower kits share Copper's enchantments at lower levels; each Legendary has all of the one below plus its specialty).
- **Price** = the pieces' `/shop` price (~$36k, ~$40.5k with a shovel) × tier exclusivity (rare 3, epic 6, legendary 20), +10% for kits that earn money, rounded to $5k; prices rise every step.
- Kits ship without Mending. Players may add it, or any other enchantment, with books in an anvil (the owner's call: enchanting kits is allowed).

### Daily rotation
- Only a few kits are for sale at a time. The shop **rotates every 24 hours** at the same midnight as daily rewards and quests (`Period.hours(24)`).
- **Few kits, all useful.** Nine kits, three per tier, each built on the gear everyone uses: armour, sword, pickaxe and axe. Each has a role (close combat, ranged, mining...) that decides where its power goes.
- Each day, `kits-per-day` kits (e.g. 3) are drawn from the pool, weighted by tier (e.g. Rare 60, Epic 30, Legendary 10). No kit appears two days in a row. With 9 kits and Legendaries leaving once sold out, a given Legendary can be gone for weeks.
- The draw is random and saved the first time a day is asked for, so a restart keeps the day's kits and nobody can predict the next day.
- **Stock per appearance** for Rare and Epic kits (e.g. Rare 5, Epic 3). It refills each time the kit is drawn. When it sells out, the kit shows "Sold out" until the rotation.
- **Legendary stock never refills on its own.** Each Legendary has a stock (e.g. 1) that carries across days. It's only drawn while it has stock left, so once the last copy sells, it leaves the rotation until an admin runs `/admin kit restock <kit> [amount]`.
- **Rising price:** each copy sold in an appearance costs more than the last (`price × growth^sold`, growth e.g. 1.15).
- **One copy per player per appearance**, so the richest player can't buy the whole stock.
- **Numbered copies:** every piece carries its kit, a serial number and the date in lore and in its item data, e.g. "Lapis #3 (8 Dec)". Serials count across all appearances, so a low number shows an early copy.
- At rotation, chat announces the day's kits, and a Legendary gets its own line.

### Buying
- `/kits` opens a menu with today's kits: tier, price, stock left, whether you've bought it, and "Next rotation in 6h 12m".
- Clicking a kit opens a **preview** of every piece (read-only, with enchantments shown) and a **Buy** button that asks for confirmation.
- Buying is all-or-nothing, on the main thread:
  1. Check that the kit is on offer today, the stock, the per-player limit, and that the inventory has a free slot for **every** piece. If any check fails, nothing is charged.
  2. Withdraw the price through `EconomyService`. The audit log records `kit lapis #3`.
  3. Record the sale (queued DB write) and give the items.
- Admins:
  - `/admin kit give <player> <kit>` (free, audited, doesn't use stock);
  - `/admin kit restock <kit> [amount]` (the only way a Legendary comes back; amount defaults to the tier's stock);
  - `/admin kit clear <kit>` forgets every copy sold or given (testing copies), so the next serial is #1; copies already out keep their number;
  - `/admin kit reroll` (draws today's kits again).

### Keeping the power contained
- **Anvil:** a kit piece can't go in the anvil's **second** slot, so its enchantments can never be moved onto normal gear. It can be repaired, renamed or enchanted with books (Mending included) in the first slot.
- `/sell` and buy orders already refuse enchanted or named items, so kit gear can't be dumped for cash.
- **The AH and `/trade` stay open** for kit gear. With kits rotating out for weeks, the resale market is where people find them between appearances, and every resale pays AH tax.
- Kit gear drops on death like any other item, so it's real PvP loot.

### Technical
- Table `kit_sales(serial, kit, buyer, day, price, time)`, table `kit_stock(kit, stock)` for Legendaries, and table `kit_days(day, kits)` for each day's draw. Both are loaded into memory at startup, so stock and limits never touch the database.
- `KitStore` (no Bukkit) handles the daily draw, stock, the per-player limit, the price curve and the sale. It takes kits as String keys, like the other stores.
- `kits.yml` is loaded **without** jar defaults (like `shop.yml`), so a kit deleted from the server's copy doesn't come back.
- Kit pieces are tagged with a `kit` key in their item data. The anvil guard checks the tag, never the name or lore.
- Tests: the same day always draws the same kits, no kit repeats from yesterday, stock runs out, Legendary stock carries over and is only drawn while above 0, restock brings it back, one copy per player, the price rises within an appearance and resets on the next, and a failed withdraw records no sale.

### Build order
1. **Done.** `KitStore` (rotation, stock, sales), `kits.yml` with the roster, and tests.
2. **Done.** The `/kits` menu, the preview, buying, the rotation announcement and the admin commands.
3. **Done.** The anvil guard, then the wiki.

### Kit roster
Every kit is a **full loadout**: a four-piece armour set, a sword, a pickaxe, an axe, and one or two extras for its character (a shield, a shovel or a bow). Gear only: nothing that gets used up. Each piece takes one inventory slot. Prices are starting guesses; all of them, the gradients and the enchantments live in `kits.yml`. No piece has Mending.

**Rare** (netherite; 5 per appearance)

| Kit | Gradient | Armour | Gear and supplies | Price |
|---|---|---|---|---|
| **Iron** | `#c8ccd2` → `#f0f2f5` | Iron Helmet (netherite helmet): Protection III, Unbreaking III. Iron Chestplate (netherite chestplate): Protection III, Unbreaking III. Iron Leggings (netherite leggings): Protection III, Unbreaking III. Iron Boots (netherite boots): Protection III, Feather Falling III, Unbreaking III | Iron Sword (netherite sword): Sharpness IV, Unbreaking III. Iron Pickaxe (netherite pickaxe): Efficiency V, Unbreaking III. Iron Axe (netherite axe): Efficiency V, Unbreaking III. Iron Bow (bow): Power VI, Punch II, Infinity, Unbreaking IV. Iron Arrow (arrow) | $100k |
| **Lapis** | `#a9bff5` → `#dfe8ff` | Lapis Helmet (netherite helmet): Protection IV, Unbreaking III. Lapis Chestplate (netherite chestplate): Protection IV, Unbreaking III. Lapis Leggings (netherite leggings): Protection IV, Unbreaking III. Lapis Boots (netherite boots): Protection IV, Feather Falling III, Unbreaking III | Lapis Sword (netherite sword): Sharpness V, Unbreaking III. Lapis Pickaxe (netherite pickaxe): Efficiency V, Unbreaking IV. Lapis Axe (netherite axe): Efficiency V, Unbreaking IV. Lapis Shield (shield): Unbreaking V | $110k |
| **Gold** | `#f5d77a` → `#fff3c4` | Gold Helmet (netherite helmet): Protection IV, Respiration III, Unbreaking IV. Gold Chestplate (netherite chestplate): Protection IV, Unbreaking IV. Gold Leggings (netherite leggings): Protection IV, Unbreaking IV. Gold Boots (netherite boots): Protection IV, Feather Falling IV, Unbreaking IV | Gold Sword (netherite sword): Sharpness V, Unbreaking IV. Gold Pickaxe (netherite pickaxe): Efficiency VI, Fortune III, Unbreaking V. Gold Axe (netherite axe): Efficiency VI, Unbreaking V. Gold Shovel (netherite shovel): Efficiency VI, Unbreaking V | $120k |

**Epic** (netherite; 3 per appearance)

| Kit | Gradient | Armour | Gear and supplies | Price |
|---|---|---|---|---|
| **Diamond** | `#8ee6e0` → `#d8fbf8` | Diamond Helmet (netherite helmet): Protection V, Respiration III, Aqua Affinity, Unbreaking IV. Diamond Chestplate (netherite chestplate): Protection V, Blast Protection IV, Unbreaking IV. Diamond Leggings (netherite leggings): Protection V, Unbreaking IV. Diamond Boots (netherite boots): Protection V, Feather Falling IV, Unbreaking IV | Diamond Sword (netherite sword): Sharpness VI, Unbreaking IV. Diamond Pickaxe (netherite pickaxe): Efficiency VII, Fortune III, Unbreaking V. Diamond Axe (netherite axe): Efficiency VII, Unbreaking V. Diamond Shield (shield): Unbreaking VI | $200k |
| **Emerald** | `#86dca4` → `#d4f7e0` | Emerald Helmet (netherite helmet): Protection V, Respiration III, Aqua Affinity, Unbreaking V. Emerald Chestplate (netherite chestplate): Protection V, Blast Protection V, Unbreaking V. Emerald Leggings (netherite leggings): Protection V, Unbreaking V. Emerald Boots (netherite boots): Protection V, Feather Falling V, Unbreaking V | Emerald Sword (netherite sword): Sharpness VI, Unbreaking V. Emerald Pickaxe (netherite pickaxe): Efficiency VII, Fortune IV, Unbreaking V. Emerald Axe (netherite axe): Efficiency VII, Unbreaking V. Emerald Bow (bow): Power VII, Flame, Infinity, Unbreaking V. Emerald Arrow (arrow) | $225k |
| **Copper** | `#f0a27a` → `#fcdcc8` | Copper Helmet (netherite helmet): Protection V, Respiration III, Aqua Affinity, Unbreaking V. Copper Chestplate (netherite chestplate): Protection V, Blast Protection VI, Unbreaking V. Copper Leggings (netherite leggings): Protection V, Unbreaking V. Copper Boots (netherite boots): Protection V, Feather Falling V, Unbreaking V | Copper Sword (netherite sword): Sharpness VI, Unbreaking V. Copper Pickaxe (netherite pickaxe): Efficiency VIII, Fortune IV, Unbreaking VI. Copper Axe (netherite axe): Efficiency VIII, Unbreaking VI. Copper Shovel (netherite shovel): Efficiency VIII, Unbreaking VI | $270k |

**Legendary** (netherite; 1 copy, restocked only by an admin)

| Kit | Gradient | Armour | Gear and supplies | Price |
|---|---|---|---|---|
| **Redstone** | `#f58a8a` → `#ffd0d0` | Redstone Helmet (netherite helmet): Protection VII, Respiration III, Aqua Affinity, Unbreaking VI. Redstone Chestplate (netherite chestplate): Protection VII, Blast Protection VI, Unbreaking VI. Redstone Leggings (netherite leggings): Protection VII, Unbreaking VI. Redstone Boots (netherite boots): Protection VII, Feather Falling VI, Unbreaking VI | Redstone Sword (netherite sword): Sharpness X, Fire Aspect III, Looting IV, Sweeping Edge IV, Unbreaking VI. Redstone Pickaxe (netherite pickaxe): Efficiency VIII, Fortune IV, Unbreaking VI. Redstone Axe (netherite axe): Efficiency VIII, Sharpness VIII, Unbreaking VI. Redstone Shield (shield): Unbreaking VIII | $790k |
| **Amethyst** | `#c6abf2` → `#e8dcff` | Amethyst Helmet (netherite helmet): Protection VII, Projectile Protection VI, Respiration III, Aqua Affinity, Unbreaking VII. Amethyst Chestplate (netherite chestplate): Protection VII, Projectile Protection VI, Blast Protection VI, Unbreaking VII. Amethyst Leggings (netherite leggings): Protection VII, Projectile Protection VI, Unbreaking VII. Amethyst Boots (netherite boots): Protection VII, Projectile Protection VI, Feather Falling VI, Unbreaking VII | Amethyst Sword (netherite sword): Sharpness X, Fire Aspect III, Looting V, Sweeping Edge IV, Unbreaking VII. Amethyst Pickaxe (netherite pickaxe): Efficiency VIII, Fortune IV, Unbreaking VII. Amethyst Axe (netherite axe): Efficiency VIII, Sharpness VIII, Unbreaking VII. Amethyst Bow (bow): Power IX, Flame, Infinity, Unbreaking VII. Amethyst Arrow (arrow) | $840k |
| **Quartz** | `#f5c6d6` → `#fff3f6` | Quartz Helmet (netherite helmet): Protection VII, Projectile Protection VI, Respiration III, Aqua Affinity, Unbreaking X. Quartz Chestplate (netherite chestplate): Protection VII, Projectile Protection VI, Blast Protection VII, Unbreaking X. Quartz Leggings (netherite leggings): Protection VII, Projectile Protection VI, Unbreaking X. Quartz Boots (netherite boots): Protection VII, Projectile Protection VI, Feather Falling VII, Unbreaking X | Quartz Sword (netherite sword): Sharpness X, Fire Aspect III, Looting V, Sweeping Edge IV, Unbreaking X. Quartz Pickaxe (netherite pickaxe): Efficiency X, Fortune V, Unbreaking X. Quartz Axe (netherite axe): Efficiency X, Sharpness VIII, Unbreaking X. Quartz Shovel (netherite shovel): Efficiency X, Unbreaking X | $890k |
The mace has no netherite version; Thunderlord's netherite armour carries it.

### Still open
- Re-check kit prices once there's sales data in `/admin eco stats`.
- Whether a kit needs a skill level too (e.g. Redstone needs Combat 30). That would tie the top end to the grind, not just money.
- Whether kit gear can be traded at all (the plan says yes), or should be bound to its buyer.

## 16. Chest shops (`chestshops/`)

A chest shop is a chest in your claim that sells to (or buys from) other players while you're away. It gives the server shopping districts and lets players set their own prices, which `/ah` (one listing at a time) and buy orders (buying only) don't cover.

### How it works
- **Making one:** put one of the item in a chest (or barrel) in your own claim, then put a wall sign on it reading `[shop]`, `sell` or `buy`, the amount per trade (1-64), and the price per trade. The item is copied from the chest (exact match, so enchanted books and potions work). The sign is rewritten (mode, amount and item, price, owner), waxed and glowing.
  - **Selling:** players buy from the chest. **Buying:** players sell into it and the owner pays from their balance.
- **Shopping:** right-click the sign or the chest. Customers never see inside. A menu shows the item, price, stock (or how many the shop still wants) and buttons for 1, 4, 16 trades or as many as possible.
- **Owners** open and stock their chest as normal, are told about each sale while online, and list their shops with `/chestshops mine`.
- **Finding shops:** `/chestshops <item>` lists shops trading it, cheapest per item first, with owner and coordinates. No teleport: walking to a shopping district is part of it.

### Balance
- **5% tax** on every trade, taken from what the seller gets (same as `/ah` and orders), so trading between players still drains money.
- **No server money is created:** shops only move money between players. Selling below `/sell` prices or buying above `/shop` prices only costs the owner.
- `max-shops: 20` per player, `min-price: $0.01` per trade (`config.yml` `chestshops`).

### Never cut
- **Atomic trades.** On the main thread, in one call: check stock, space and the payer's balance; move the money (`EconomyService.transfer` with tax, one DB transaction); then move the items. Matching uses the saved item, never the clicked one.
- **Nothing leaks out of a shop chest.** Only the owner opens or breaks it (members and visitors get the shop menu). Hoppers and hopper minecarts can fill but never empty it; explosions and pistons can't touch it; both halves of a double chest count; the sign is waxed.
- **Claims only.** If the claim is lost (expiry or unclaim) or the chest is gone, the shop closes on its next use.
- **Audit:** every trade is a `transfer` row (`chestshop #id 16 wheat`) plus a `withdraw` row for the tax, so Discord's econ channel and `/admin eco stats` show it.

### Build order
1. Store, creation via sign, protection. **Done.**
2. Customer menu and trades, with tests. **Done.**
3. Floating item displays above shops (non-persistent `ItemDisplay`, respawned on chunk load), and an offline sales summary on join (`chest_shop_away`). **Done.**

### Still open
- Whether shops are allowed in the wilderness. Claims-only is safer and is the current rule.

---

## 17. Server basics (`combat/`, `teleport/`, `messages/`, `afk/`)

**Done.**
- **Combat tag:** player-vs-player hits tag both players for `combat.tag-seconds`. While tagged they can't teleport, and leaving the server kills them (kicks don't count).
- **Teleport warmup:** every teleport goes through `Teleporter`, which waits `teleport.warmup-seconds`. Moving or taking damage cancels it.
- **`/back`:** returns you to your last death point, once. Death points are kept in memory only.
- **`/msg` and `/r`:** private messages. They're never relayed to Discord.
- **AFK:** a player is marked AFK after `afk.minutes` with no head turning, chat, commands or clicks. Position changes don't count, so AFK pools don't keep anyone active.
- **Config upkeep:** `core/DefaultFiles` replaces server copies of the feature YAMLs that nobody edited (fingerprint matches a shipped version: `shipped-history.txt` from git for versions before this, `shipped-defaults.txt` on the server after), so updates need no deleting. Edited copies stay.
- **Backups:** `data.db` is copied to `backups/` a minute after startup, then every `backups.interval-hours`. The newest `backups.keep` copies are kept.

### Still open
- Whether AFK players should stop spawners spawning. AFK farming is allowed for now.

---

## 18. Tokens (`tokens/`)

**Done.** A Tokens button in `/shop` (and `/tokens`), configured in `tokens.yml`.
- **Fly vouchers** (1h $12,500, 2h $24,000, 5h $55,000; first $3,000/h, raised because farm owners could fly all the time; startup moves untouched old prices up): add fly time, stored per player (`fly_time`). `/fly` turns flight on anywhere. Time only runs while airborne, with white dust at the feet. Combat or running out turns it off and forgives the next fall.
- **Wands** (sell, smelt, condense) with limited uses. Sold like kits (stock, one per player, +10% per copy), but every wand is on sale daily and stock refills at midnight (`wand_sales`, `wand_restock`).
- Vouchers and wands are marked by item data and kept out of crafting, crafters and furnaces.
- Admin: `/admin tokens give <player> <fly <hours> | wand> [amount]`, `restock <wand> <amount>` (today only), `fly <player> <add | set> <minutes>`.

---

## 19. Events (`events/`)

**Done.** `/admin event <name> <sell-mult> <xp-mult>` starts a server-wide event (one at a time, saved in `server_event`), `stop` ends it.
- The sell multiplier joins the weekly deal in `SellService`'s base price, so every sell price shown or paid includes it.
- The XP multiplier scales skill XP and the per-minute XP cap with it.
- The scoreboard's `<event>` line only shows while an event runs.

---

## 20. Skills rework: mcMMO-style (`skills/`)

**Done (phases 1-6)** (roster + migration, per-skill pages, power level, `/skills top`, `/skills <player>`, `<power>`; abilities, gathering, combat, fishing, Repair and Salvage, balance pass). Re-tune with real player data. Make skills feel like mcMMO: a skill per tool, **active abilities** you trigger with a right-click, **sub-skills that unlock at set levels**, and a power level to compete on. Parties/guilds are not needed: claim roles cover them.

### What stays
- `SkillStore`, XP per action, the XP curve (`curve-base × L^1.5`), the per-minute XP cap, xp-chance/variance, placed-block tracking, reduced spawner-mob XP, the event XP multiplier, the boss bar and level-up title.
- Levels never stop; bonuses grow to `bonus-max-level` (100). Every number lives in `skills.yml`.

### Skill roster (mcMMO name → what it replaces)
| Skill | Trains by | Active ability (tool) | Sub-skills (unlock level) |
|---|---|---|---|
| **Mining** | Stone, ores | **Super Breaker** (pickaxe): fast mining, triple ore drops | Double Drops (0), Blast Mining: TNT mines more, takes less damage (25) |
| **Woodcutting** | Logs | **Tree Feller** (axe): whole tree at once, up to `tree-feller-max-logs` | Double Drops (0), Leaf Blower: instant leaves (10), Knock on Wood: saplings/apples from Tree Feller (35) |
| **Excavation** | Dirt, sand, gravel, clay, soul sand | **Giga Drill Breaker** (shovel): fast digging, triple treasure chance | Archaeology: treasure tiers by level (0), Double Drops (10) |
| **Herbalism** (was Farming) | Grown crops, plus mushrooms/flowers/vines | **Green Terra** (hoe): triple crop drops, mossy/greening blocks on right-click | Double Drops (0), Green Thumb: auto-replant (10, chance grows to 100% at 50), Farmer's Diet (20), Hylian Luck: finds from bushes/flowers (35) |
| **Swords** (from Combat) | Sword damage dealt | **Serrated Strikes** (sword): hits nearby mobs too and makes them bleed | Rupture/bleed (0), Counter Attack: reflect part of a hit while blocking (20), Stab: bonus damage (50) |
| **Axes** (from Combat) | Axe damage dealt | **Skull Splitter** (axe): area damage around the target | Critical Strikes (0), Axe Mastery: bonus damage (10), Armor Impact: extra armour wear (25), Greater Impact: knockback (35) |
| **Unarmed** (was Brawler) | Fist damage dealt | **Berserk** (fist): +50% damage, instant-break dirt/sand/glass-free blocks | Iron Arm: bonus damage (0), Arrow Deflect (20), Disarm: knock the weapon *into their inventory*, not on the floor (25), Iron Grip: resist disarm (50) |
| **Archery** | Bow/crossbow damage, more for long shots | none (mcMMO has none) | Skill Shot: bonus damage (0), Arrow Retrieval: arrows back from kills (5), Daze: PvP nausea + extra damage (25) |
| **Acrobatics** | Fall damage, dodges | none | Roll (0), Graceful Roll: sneak for a double roll chance (10), Dodge: halve a hit's damage (20) |
| **Fishing** | Catches | none | Treasure Hunter: loot tiers by level (0), Master Angler: faster bites (10), Shake: hook a mob to pull an item from it (15), Fisherman's Diet (20), Ice Fishing (25) |
| **Repair** (new) | Repairing | none | Right-click an **iron block** with a damaged tool/armour to repair it with its material; level raises repair amount and adds a chance of double repair. Kit pieces: allowed (same as anvil). |
| **Salvage** (new) | Salvaging | none | Right-click a **gold block** to break an item into part of its materials, by durability; level raises the share. **Kit pieces and enchanted items refused** (no turning kits into netherite). |
| **Endurance** (ours, kept) | Damage taken and survived | none | +1 max heart per 25 levels. Not mcMMO; kept so nobody loses health they earned. |

Left out on purpose: **Alchemy, Taming, Smelting** (big, low value here; Smelting would also overlap the Smelt Wand). Could come later.

### Active abilities (mcMMO rules)
- **Ready:** right-click with the tool (or an empty hand for Berserk) → "You ready your pickaxe". Ready lasts 4 s.
- **Activate:** break a matching block / hit a mob while ready → the ability runs. Sneak + right-click never readies, so placing blocks and opening chests stay normal.
- **Length:** `ability-base-seconds` (2) + 1 s per `ability-levels-per-second` (5) levels, capped at `ability-max-seconds` (20).
- **Cooldown:** `ability-cooldown-seconds` (240) per ability, shown in the action bar and on `/skills`. "Your Super Breaker is ready again" when it ends.
- Abilities work in claims only where the player could break/hit anyway; PvP parts (bleed, Skull Splitter, Daze, Disarm) only where PvP is allowed, and they combat-tag like any hit.
- `/skills abilities` turns readying off for players who find the right-click annoying (saved).

### Social / competition
- **Power level** = sum of all skill levels. A `<power>` scoreboard placeholder.
- `/skills top [skill]` (like `/mctop`): top 10 by power level or one skill, read from memory (all XP is already loaded).
- `/skills <player>` (like `/inspect`): another player's levels.
- Chat announcement on milestone levels (already there), plus on first unlock of an ability.

### `/skills` GUI
- Main page: each skill's level, progress bar and ability cooldown; power level at the top.
- Clicking a skill opens its page: every sub-skill with its unlock level, current value ("Double Drops: 34% chance") and locked/unlocked state, plus how to train it.

### Economy interplay (the part mcMMO doesn't worry about)
- Triple drops from Super Breaker/Green Terra/Tree Feller raise income: all of it still goes through `/sell` fatigue and the market, and placed blocks never count. Re-check the per-hour income at max level against today's numbers before shipping.
- Salvage must never return more than `/sell` pays for the item's materials, so shop items can't be laundered into cash (shop buy price is already above the ingredient value).
- Excavation/Fishing treasure tables stay small and in `skills.yml`; no diamonds faster than mining (same rule as now).
- Spawner mobs: abilities and bleed work, XP stays reduced. Stacked mobs still count as N for quests.

### Migrating existing XP
- `brawler` → `unarmed`, `farming` → `herbalism` (renamed keys, one-time SQL on startup, flagged so it runs once).
- `combat` → copied to **both** `swords` and `axes`, so nobody loses levels on the weapon they used.
- Old `skills.yml` keys: `loadWithDefaults` fills the new sections; renamed sections are read from the old name once if the new one is missing.

### Technical
- `Ability` (pure: ready/active/cooldown timestamps per player, no Bukkit) with a test for ready window, length by level, cooldown and refresh.
- `SubSkills`: unlock levels and values read from `skills.yml`, used by both listeners and the GUI so the GUI never lies.
- Split `SkillListeners` (313 lines) into one listener per group: gathering, combat, fishing, repair/salvage.
- Tests: migration (renames + combat copy), ability timing, salvage never beating `/sell` for a sample of items.

### Build order
1. **Done.** New roster + migration, per-skill GUI page (sub-skills listed in `SkillsCommand.subs`, read from the same settings as the listeners), power level, `/skills top`, `/skills <player>`. `Ability` moved to phase 2, where its first users are.
   - Swords: swords, spears, tridents. Axes: axes, maces. Old `brawler`/`farming`/`combat` sections in a server's `skills.yml` are ignored; the new sections fall back to the jar.
2. **Done.** `Abilities` (pure, tested), readying on right-click, `/skills abilities` (player data), and the gathering skills in `GatheringListener`. Tree Feller is now only the ability (no more random chance), asks claims per log with a real break event and wears the axe per log. Green Terra's block greening, Excavation's treasure tiers and Woodcutting's Knock on Wood XP were left out. Was: Mining, Woodcutting, Excavation, Herbalism with their abilities.
3. **Done.** Combat in `CombatListener`, readying shared in `AbilityListener` (an axe readies Tree Feller and Skull Splitter; the next action picks). Area hits only reach hostile mobs and players. Counter Attack works while holding a sword (modern swords can't block). Arrow Retrieval left out: Arrow Saver already covers arrows. Critical Strikes skip maces.
4. **Done.** Fishing in `FishingListener`: Treasure Hunter (weighted tiers in `skills.yml`), Shake (the mob's own loot table, one item, hurts it; never spawner mobs), Fisherman's Diet, Ice Fishing (asks claims first).
5. **Done.** `RepairListener`: repair material from vanilla's `isRepairableBy`; Arcane Forging (an enchantment may drop a level per repair) replaces the anvil's "Too expensive" as what keeps kit gear wearing out. Salvage counts the material in the item's crafting recipe (`RepairMath`, tested: never more than the recipe), refuses enchanted, renamed and kit gear; netherite gear gives scrap.
6. **Done.** Balance pass (modelled, no player data yet). Strip mining at diamond level, ~240 ores/hour (60 coal, 50 iron, 40 copper, 30 redstone, 10 lapis, 10 gold, 8 diamond, 1 emerald), sold at 35% of buy, Super Breaker saved for every diamond vein:

   | Level | Before the rework (no Fortune / Fortune III) | After |
   |---|---|---|
   | 0 | $929 / $2,044 | same |
   | 25 | $1,208 / $2,323 | $1,384 / $2,711 |
   | 50 | $1,487 / $2,602 | $1,851 / $3,403 |
   | 100 | $2,044 / $3,159 | $2,808 / $4,839 |

   - With a flat x3, Super Breaker at level 5 already gave $1,914 / $3,876 at level 25 (saving it for diamonds triples every vein, since veins come slower than the 4-minute cooldown). So ability multipliers (Super Breaker drops, Green Terra drops, Giga Drill finds) now grow from x1 at level 0 to x3 at 100 (`SkillService.abilityTimes`).
   - Fishing treasure: ~$26/hour at 25, ~$260/hour at 100 (240 catches/hour); Herbalism x1.6 drops and Woodcutting x1.5 logs at 100. Both small next to mining and spawners.
   - Ability length (2 s + 1 per 5 levels, max 20) and the 4-minute cooldown are unchanged: 7.7% uptime at 100.
   - Watch with real data: Fortune III + Super Breaker on diamonds (+53% at 100), and PvP damage stacking on Legendary kit swords (Limit Break + Stab + Rupture).

### Decided
- Endurance stays. Disarm puts the weapon in the target's inventory. Repair and Salvage are in. Combat XP is copied to both Swords and Axes. No Alchemy, Taming or Smelting for now.
