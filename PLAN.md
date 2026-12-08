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
- Admins with `smpcore.claims.bypass` can build anywhere. `smpcore.claims.admin` (op) gives `/claim admin spawn [radius] | unclaim | delete | settings | info`. The **server claim** (`/claim admin spawn`) protects spawn, with no chunk balance or claim limit.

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
- Action bar on crossing a border: "Entering <claim name> (<owner>)" or "Entering the wild".
- `/claim show` draws particle borders around nearby claim edges for 10 seconds, rendered only for that player.
- A clear red message when an action is blocked, rate-limited so mining against a wall doesn't spam chat.

### Interplay with other features
- `/rtp` skips claimed chunks.
- `/sethome` and `/pwarp create` in someone else's claim need the **Set homes and player warps** permission. Visiting a warp inside a claim is fine, so public farms can have a warp.
- **Done.** The scoreboard shows the claim you're standing in (`<claim>`, the Land line).

### Expiry
- If the owner is offline for **30 real days**, all their claims expire and the land becomes wild. Their chunk balance and bought chunks stay with them, so they can reclaim when they're back.
- Containers stay as they are, so abandoned bases are lootable.
- Admins see an "expires in" line in `/claim admin info`.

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
- A kit is a full loadout in `kits.yml` (armour set, weapon or tools, supplies): material, display name, lore, and enchantments that **may go past vanilla caps** (applied with `addUnsafeEnchantment`). Each kit has a **tier** (Rare, Epic or Legendary) and a price. Roster: see "Kit roster" below.
- **Every kit has its own pieces**, named after the kit and the item: "Angler Chestplate", "Angler Fishing Rod". No kit is built from another kit's gear.
- **The kit's icon is its chestplate**, so the menu shows at a glance what each kit is made of (iron, diamond, netherite).
- **Names are bold gradients**, one gradient per kit, on the kit's icon and on every piece (`<bold><gradient:#7a5cff:#e05cff>Reaper Sword`). Kit item names are the one place outside the UI palette, because they're items, not menus.
- **Netherite is for Legendary kits only.** Rare kits use iron, diamond or plain gear, and Epic kits use diamond.
- No Mending on any kit piece, and Mending can't be added later. Kit gear wears out, so the top end keeps spending money (anvil repair with materials still works, until vanilla's "Too expensive").

### Daily rotation
- Only a few kits are for sale at a time. The shop **rotates every 24 hours** at the same midnight as daily rewards and quests (`Period.hours(24)`).
- Each day, `kits-per-day` kits (e.g. 4) are drawn from the pool, weighted by tier (e.g. Rare 60, Epic 30, Legendary 10). No kit appears two days in a row. With ~20 kits, a given Legendary can be gone for weeks.
- The draw is random and saved the first time a day is asked for, so a restart keeps the day's kits and nobody can predict the next day.
- **Stock per appearance** for Rare and Epic kits (e.g. Rare 5, Epic 3). It refills each time the kit is drawn. When it sells out, the kit shows "Sold out" until the rotation.
- **Legendary stock never refills on its own.** Each Legendary has a stock (e.g. 1) that carries across days. It's only drawn while it has stock left, so once the last copy sells, it leaves the rotation until an admin runs `/kits admin restock <kit> [amount]`.
- **Rising price:** each copy sold in an appearance costs more than the last (`price × growth^sold`, growth e.g. 1.15).
- **One copy per player per appearance**, so the richest player can't buy the whole stock.
- **Numbered copies:** every piece carries its kit, a serial number and the date in lore and in its item data, e.g. "Reaper #3 (8 Dec)". Serials count across all appearances, so a low number shows an early copy.
- At rotation, chat announces the day's kits, and a Legendary gets its own line.

### Buying
- `/kits` opens a menu with today's kits: tier, price, stock left, whether you've bought it, and "Next rotation in 6h 12m".
- Clicking a kit opens a **preview** of every piece (read-only, with enchantments shown) and a **Buy** button that asks for confirmation.
- Buying is all-or-nothing, on the main thread:
  1. Check that the kit is on offer today, the stock, the per-player limit, and that the inventory has a free slot for **every** piece. If any check fails, nothing is charged.
  2. Withdraw the price through `EconomyService`. The audit log records `kit Reaper #3`.
  3. Record the sale (queued DB write) and give the items.
- Admins:
  - `/kits admin give <player> <kit>` (free, audited, doesn't use stock);
  - `/kits admin restock <kit> [amount]` (the only way a Legendary comes back; amount defaults to the tier's stock);
  - `/kits admin reroll` (draws today's kits again).

### Keeping the power contained
- **Anvil:** a kit piece can't go in the anvil's **second** slot, so its enchantments can never be moved onto normal gear. It can be repaired or renamed in the first slot. A result that would add Mending to a kit piece is blocked.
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
Every kit is a **full loadout**: a four-piece armour set, its weapon or tools, and themed supplies. Each piece takes one inventory slot. Prices are starting guesses; all of them, the gradients and the enchantments live in `kits.yml`. No piece has Mending.

**Rare** (iron, chainmail or leather armour; 5 per appearance)

| Kit | Gradient | Armour | Gear and supplies | Price |
|---|---|---|---|---|
| **Brawler** | `#ff8a5c` → `#ffd36e` | Brawler Helmet (iron helmet): Protection V, Unbreaking IV. Brawler Chestplate (iron chestplate): Protection V, Unbreaking IV. Brawler Leggings (iron leggings): Protection V, Unbreaking IV. Brawler Boots (iron boots): Protection V, Feather Falling IV, Unbreaking IV | Brawler Sword (diamond sword): Sharpness VI, Knockback III, Unbreaking IV. Brawler Shield (shield): Unbreaking V. Brawler Cooked Beef (32 cooked beef) | $60k |
| **Ranger** | `#8fd96b` → `#e8f59a` | Ranger Helmet (leather helmet): Protection V, Projectile Protection V, Unbreaking IV. Ranger Chestplate (chainmail chestplate): Protection V, Projectile Protection V, Unbreaking IV. Ranger Leggings (chainmail leggings): Protection V, Projectile Protection V, Unbreaking IV. Ranger Boots (chainmail boots): Protection V, Feather Falling IV, Unbreaking IV | Ranger Bow (bow): Power VI, Punch III, Flame, Infinity, Unbreaking IV. Ranger Sword (iron sword): Sharpness V, Unbreaking IV. Ranger Arrow (arrow) | $65k |
| **Prospector** | `#c9a66b` → `#ffe08a` | Prospector Helmet (iron helmet): Protection IV, Respiration III, Unbreaking IV. Prospector Chestplate (iron chestplate): Protection IV, Blast Protection V, Unbreaking IV. Prospector Leggings (iron leggings): Protection IV, Unbreaking IV. Prospector Boots (iron boots): Protection IV, Feather Falling IV, Unbreaking IV | Prospector Pickaxe (diamond pickaxe): Efficiency VI, Fortune IV, Unbreaking IV. Prospector Torch (64 torch). Prospector Bread (32 bread) | $85k |
| **Lumberjack** | `#a0522d` → `#e0b07a` | Lumberjack Helmet (leather helmet): Protection V, Unbreaking IV. Lumberjack Chestplate (iron chestplate): Protection IV, Unbreaking IV. Lumberjack Leggings (iron leggings): Protection IV, Unbreaking IV. Lumberjack Boots (iron boots): Protection IV, Feather Falling IV, Unbreaking IV | Lumberjack Axe (diamond axe): Efficiency VII, Sharpness V, Unbreaking V. Lumberjack Shears (shears): Efficiency V, Unbreaking V. Lumberjack Apple (32 apple) | $60k |
| **Angler** | `#5ec8ff` → `#b8f0ff` | Angler Helmet (leather helmet): Protection V, Respiration III, Unbreaking V. Angler Chestplate (leather chestplate): Protection V, Unbreaking V. Angler Leggings (leather leggings): Protection V, Unbreaking V. Angler Boots (leather boots): Protection V, Depth Strider III, Unbreaking V | Angler Fishing Rod (fishing rod): Luck of The Sea V, Lure IV, Unbreaking V. Angler Oak Boat (oak boat). Angler Bucket (bucket) | $60k |
| **Harvester** | `#f5d76e` → `#9be36b` | Harvester Helmet (leather helmet): Protection V, Unbreaking IV. Harvester Chestplate (iron chestplate): Protection IV, Unbreaking IV. Harvester Leggings (iron leggings): Protection IV, Unbreaking IV. Harvester Boots (iron boots): Protection IV, Feather Falling IV, Unbreaking IV | Harvester Hoe (diamond hoe): Fortune V, Efficiency VI, Unbreaking V. Harvester Wheat Seeds (64 wheat seeds). Harvester Bone Meal (64 bone meal) | $75k |
| **Sentinel** | `#b0c4de` → `#ffffff` | Sentinel Helmet (iron helmet): Protection V, Thorns III, Unbreaking IV. Sentinel Chestplate (iron chestplate): Protection V, Thorns III, Unbreaking IV. Sentinel Leggings (iron leggings): Protection V, Thorns III, Unbreaking IV. Sentinel Boots (iron boots): Protection V, Thorns III, Unbreaking IV | Sentinel Sword (iron sword): Sharpness V, Unbreaking IV. Sentinel Shield (shield): Unbreaking V. Sentinel Golden Apple (4 golden apple) | $95k |
| **Burrower** | `#8b6b4a` → `#d9c3a0` | Burrower Helmet (iron helmet): Protection IV, Respiration III, Unbreaking IV. Burrower Chestplate (iron chestplate): Protection IV, Unbreaking IV. Burrower Leggings (iron leggings): Protection IV, Unbreaking IV. Burrower Boots (iron boots): Protection IV, Feather Falling V, Unbreaking IV | Burrower Shovel (diamond shovel): Efficiency VIII, Unbreaking V. Burrower Ender Pearl (16 ender pearl). Burrower Torch (64 torch) | $60k |

**Epic** (diamond armour; 3 per appearance)

| Kit | Gradient | Armour | Gear and supplies | Price |
|---|---|---|---|---|
| **Reaper** | `#7a5cff` → `#e05cff` | Reaper Helmet (diamond helmet): Protection V, Unbreaking V. Reaper Chestplate (diamond chestplate): Protection V, Unbreaking V. Reaper Leggings (diamond leggings): Protection V, Unbreaking V. Reaper Boots (diamond boots): Protection V, Feather Falling V, Unbreaking V | Reaper Sword (diamond sword): Sharpness VII, Fire Aspect III, Looting IV, Sweeping Edge IV, Unbreaking V. Reaper Bow (bow): Power VI, Infinity, Unbreaking V. Reaper Arrow (arrow) | $240k |
| **Excavator** | `#ffb347` → `#ff6e3a` | Excavator Helmet (diamond helmet): Protection V, Respiration III, Aqua Affinity, Unbreaking V. Excavator Chestplate (diamond chestplate): Protection V, Blast Protection VI, Unbreaking V. Excavator Leggings (diamond leggings): Protection V, Unbreaking V. Excavator Boots (diamond boots): Protection V, Feather Falling V, Unbreaking V | Excavator Pickaxe (diamond pickaxe): Efficiency VIII, Fortune IV, Unbreaking V. Excavator Shovel (diamond shovel): Efficiency VIII, Unbreaking V. Excavator Torch (64 torch) | $260k |
| **Marksman** | `#6ee0c8` → `#5e9bff` | Marksman Helmet (diamond helmet): Projectile Protection VI, Unbreaking V. Marksman Chestplate (diamond chestplate): Projectile Protection VI, Unbreaking V. Marksman Leggings (diamond leggings): Projectile Protection VI, Unbreaking V. Marksman Boots (diamond boots): Projectile Protection VI, Feather Falling V, Unbreaking V | Marksman Crossbow (crossbow): Piercing V, Quick Charge IV, Unbreaking V. Marksman Sword (diamond sword): Sharpness V, Unbreaking V. Marksman Spectral Arrow (64 spectral arrow) | $200k |
| **Tidecaller** | `#3ad0ff` → `#2a6bff` | Tidecaller Helmet (turtle helmet): Protection V, Respiration V, Aqua Affinity, Unbreaking V. Tidecaller Chestplate (diamond chestplate): Protection V, Unbreaking V. Tidecaller Leggings (diamond leggings): Protection V, Unbreaking V. Tidecaller Boots (diamond boots): Protection V, Depth Strider III, Unbreaking V | Tidecaller Trident (trident): Impaling VII, Loyalty IV, Channeling, Unbreaking V. Tidecaller Conduit (conduit) | $230k |
| **Skyrunner** | `#b8e8ff` → `#ffffff` | Skyrunner Helmet (diamond helmet): Protection V, Unbreaking V. Skyrunner Chestplate (diamond chestplate): Protection V, Unbreaking V. Skyrunner Leggings (diamond leggings): Protection V, Unbreaking V. Skyrunner Boots (diamond boots): Feather Falling VI, Protection V, Unbreaking V | Skyrunner Elytra (elytra): Unbreaking VI. Skyrunner Firework Rocket (64 firework rocket) | $280k |
| **Juggernaut** | `#8a8a8a` → `#e0e0e0` | Juggernaut Helmet (diamond helmet): Protection VI, Thorns IV, Unbreaking V. Juggernaut Chestplate (diamond chestplate): Protection VI, Thorns IV, Unbreaking V. Juggernaut Leggings (diamond leggings): Protection VI, Thorns IV, Unbreaking V. Juggernaut Boots (diamond boots): Protection VI, Thorns IV, Unbreaking V | Juggernaut Axe (diamond axe): Sharpness VI, Unbreaking V. Juggernaut Shield (shield): Unbreaking VI | $250k |
| **Pyromancer** | `#ff5e3a` → `#ffd15e` | Pyromancer Helmet (diamond helmet): Fire Protection VI, Unbreaking V. Pyromancer Chestplate (diamond chestplate): Fire Protection VI, Unbreaking V. Pyromancer Leggings (diamond leggings): Fire Protection VI, Unbreaking V. Pyromancer Boots (diamond boots): Fire Protection VI, Feather Falling V, Unbreaking V | Pyromancer Bow (bow): Power VII, Flame, Infinity, Unbreaking V. Pyromancer Sword (diamond sword): Sharpness V, Fire Aspect III, Unbreaking V. Pyromancer Arrow (arrow). Pyromancer Fire Charge (16 fire charge) | $200k |

**Legendary** (netherite armour; 1 copy, restocked only by an admin)

| Kit | Gradient | Armour | Gear and supplies | Price |
|---|---|---|---|---|
| **Warlord** | `#c0392b` → `#ffa95e` | Warlord Helmet (netherite helmet): Protection VI, Unbreaking V. Warlord Chestplate (netherite chestplate): Protection VI, Unbreaking V. Warlord Leggings (netherite leggings): Protection VI, Unbreaking V. Warlord Boots (netherite boots): Protection VI, Feather Falling V, Soul Speed III, Unbreaking V | Warlord Sword (netherite sword): Sharpness VII, Knockback II, Sweeping Edge IV, Unbreaking V. Warlord Shield (shield): Unbreaking VI. Warlord Golden Apple (16 golden apple) | $700k |
| **Thunderlord** | `#ffe45e` → `#5ec8ff` | Thunderlord Helmet (netherite helmet): Protection VI, Unbreaking V. Thunderlord Chestplate (netherite chestplate): Protection VI, Unbreaking V. Thunderlord Leggings (netherite leggings): Protection VI, Unbreaking V. Thunderlord Boots (netherite boots): Protection VI, Feather Falling VI, Unbreaking V | Thunderlord Mace (mace): Density VII, Breach V, Wind Burst III, Unbreaking V. Thunderlord Wind Charge (64 wind charge) | $650k |
| **Worldbreaker** | `#6b3fa0` → `#ff9e5e` | Worldbreaker Helmet (netherite helmet): Protection VI, Respiration III, Aqua Affinity, Unbreaking V. Worldbreaker Chestplate (netherite chestplate): Protection VI, Blast Protection VI, Unbreaking V. Worldbreaker Leggings (netherite leggings): Protection VI, Unbreaking V. Worldbreaker Boots (netherite boots): Protection VI, Feather Falling VI, Unbreaking V | Worldbreaker Pickaxe (netherite pickaxe): Efficiency X, Fortune V, Unbreaking X. Worldbreaker Shovel (netherite shovel): Efficiency X, Unbreaking X. Worldbreaker Axe (netherite axe): Efficiency X, Unbreaking X | $800k |
| **Dragonslayer** | `#9b5cff` → `#ff5ee0` | Dragonslayer Helmet (netherite helmet): Protection VI, Unbreaking V. Dragonslayer Chestplate (netherite chestplate): Protection VI, Unbreaking V. Dragonslayer Leggings (netherite leggings): Protection VI, Unbreaking V. Dragonslayer Boots (netherite boots): Protection VI, Feather Falling VI, Unbreaking V | Dragonslayer Sword (netherite sword): Sharpness X, Looting V, Fire Aspect III, Unbreaking V. Dragonslayer Bow (bow): Power VIII, Infinity, Unbreaking V. Dragonslayer Arrow (arrow) | $750k |
| **Sovereign** | `#ffd700` → `#ffffff` | Sovereign Helmet (netherite helmet): Protection VII, Thorns V, Respiration III, Unbreaking X. Sovereign Chestplate (netherite chestplate): Protection VII, Thorns V, Unbreaking X. Sovereign Leggings (netherite leggings): Protection VII, Thorns V, Unbreaking X. Sovereign Boots (netherite boots): Protection VII, Feather Falling VI, Unbreaking X | Sovereign Axe (netherite axe): Sharpness IX, Efficiency VIII, Unbreaking X. Sovereign Totem of Undying (2 totem of undying). Sovereign Enchanted Golden Apple (2 enchanted golden apple) | $800k |
The mace has no netherite version; Thunderlord's netherite armour carries it.

### Still open
- Final prices. Fortune and Looting above III (Prospector, Harvester, Excavator, Reaper, Worldbreaker, Dragonslayer) raise income from ores, crops and spawners, so those kits pay for themselves over time.
- Whether a kit needs a skill level too (e.g. Reaper needs Combat 30). That would tie the top end to the grind, not just money.
- Whether kit gear can be traded at all (the plan says yes), or should be bound to its buyer.
