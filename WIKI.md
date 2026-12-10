# salt's smp wiki

**IP:** `mc.statcord.xyz`

An economy SMP: earn money by gathering and selling, then spend it in the shop, the auction house, on spawners and name tags, or in coinflips with other players. Your skills level up as you play and give you permanent bonuses. Claim land to protect your base, post buy orders for what you need, keep your daily streak going, and save up for a kit of overpowered gear.

---

## Quick start

1. `/daily` for free money, then `/rtp` to find a spot away from spawn.
2. `/claim` the chunk you build in. Your first 5 chunks are free.
3. Mine, farm, fish or fight, and pick a quest in `/quests` for a bonus.
4. `/sell` what you gathered, or fill someone's `/orders` for a better price.
5. Check **Market** in `/shop` for this week's deals and what's rising: prices move, so selling at the right time pays more.
6. Spend it, or grow it on `/ah`.

You start with **$500**.

---

## Commands

| Command | What it does |
|---|---|
| `/balance [player]` (`/bal`, `/money`) | Your balance, or someone else's |
| `/pay <player> <amount>` | Send money |
| `/baltop [page]`, `/lb` | Richest players |
| `/chestshops [item \| mine]` | Find chest shops selling or buying an item, or list yours |
| `/shop [category or search]` | Buy items and spawners; `/shop 3` or `/shop <name>` jumps to a category, anything else searches (`/shop oak log`) |
| `/sell` | Sell menu (has a **Sell all** button) |
| `/sell hand` | Sell the stack in your hand |
| `/sell all` | Sell everything sellable in your inventory (never armour or offhand) |
| `/ah` (`/auction`) | Open the auction house |
| `/ah list <price>` | List the item in your hand |
| `/daily` (`/rewards`) | Claim your daily reward |
| `/orders` | Browse and fill buy orders |
| `/orders create <item\|hand> <amount> <price each>` | Place a buy order |
| `/kits` (`/kit`) | Today's kits: preview and buy |
| `/trade <player>` | Ask a nearby player to trade |
| `/trade accept\|deny <player>` | Answer a trade request |
| `/trade toggle` | Turn trade requests on or off |
| `/coinflip [amount]` (`/cf`) | Open coinflips, or start one |
| `/coinflip cancel` | Cancel your open coinflips |
| `/tpa <player>` | Ask to teleport to a player |
| `/tpahere <player>` | Ask a player to teleport to you |
| `/tpaccept [player]` (`/tpyes`) | Accept a teleport request |
| `/tpdeny [player]` (`/tpno`) | Deny a teleport request |
| `/tptoggle` | Turn teleport requests on or off |
| `/spawn` | Go back to the world spawn |
| `/back` | Teleport to where you last died (once) |
| `/msg <player> <message>` (`/tell`, `/w`, `/m`) | Private message |
| `/r <message>` (`/reply`) | Reply to your last private message |
| `/afk` | Mark yourself as away |
| `/fly` | Turn flight on or off, using fly time |
| `/tokens` | Fly vouchers and wands (also a button in `/shop`) |
| `/rtp` (`/wild`) | Teleport to a random safe spot in the overworld |
| `/claim` | Open the claim map: claim, unclaim, buy chunks, settings |
| `/claim here` / `/claim unclaim` | Claim or unclaim the chunk you're standing in |
| `/claim show` | Turn particle outlines of nearby claims on or off |
| `/claim add\|remove <player>` | Add or remove a member of the claim you're standing in |
| `/claim rename <name>` | Rename the claim you're standing in |
| `/claim info` | Who owns this chunk, and how many chunks you have left |
| `/sethome [name]` | Save a home where you stand |
| `/home [name]` | Teleport to a home |
| `/homes` | List your homes |
| `/delhome [name]` | Delete a home |
| `/pwarp` (`/pw`, `/warps`) | Browse player warps |
| `/pwarp <name>` | Warp to a player warp |
| `/pwarp create <name>` | Create a warp where you stand |
| `/pwarp delete <name>` | Delete your warp |
| `/pwarp feature <name>` | Buy a featured spot for your warp |
| `/skills [player]` | Skill levels and bonuses; `/skills top [skill]` for the leaderboard |
| `/quests` (`/quest`) | Today's quests |
| `/tag` (`/tags`) | Create, edit and take off name tags |
| `/sb` | Show or hide the sidebar |

Requests (trade and teleport) come with clickable **[Accept]** and **[Deny]** buttons in chat.

---

## Shop and selling

### Buying

- `/shop` sells blocks, materials, food, mob drops, tools and more in 10 tabs laid out like the creative menu (Building, Colored, Natural, Functional, Redstone, Tools & Utilities, Combat, Food & Drinks, Ingredients, Spawn Eggs), plus mob spawners. **Spawn Eggs** has every mob except the bosses: farm animals from $150, pets and mounts $500, hostiles $300 to $2,500, villagers $5,000 and shulkers $10,000. Eggs cost far more than the mob's drops sell for, and can't be used to change a spawner's mob. Stairs, slabs, walls and fences sit right next to their block.
- Hover a category to see some of what's in it. Each category has a shortcut: `/shop 3`, or `/shop` plus its name (tab completes).

| # | Category | What's in it |
|---|---|---|
| 1 | **Building Blocks** | Stone, bricks, wood, copper, and every stair, slab, wall and fence |
| 2 | **Colored Blocks** | Wool, carpet, terracotta, concrete, stained glass, dyes, beds, candles, banners |
| 3 | **Nature** | Dirt, sand, ice, saplings, leaves, flowers and plants, ocean blocks and coral |
| 4 | **Ores & Minerals** | Coal, iron, gold, copper, redstone, lapis, emeralds, diamonds, netherite |
| 5 | **Farming & Mob Drops** | Crops, seeds, food, and drops like bones, string and gunpowder |
| 6 | **Tools & Combat** | Tools, weapons, armour, arrows, buckets, compasses and other gear |
| 7 | **Redstone & Transport** | Redstone parts, rails, minecarts, boats |
| 8 | **Utility & Decoration** | Workstations, storage, lighting, decoration, brewing |
| 9 | **Nether & End** | Nether and End blocks and items |
| 10 | **Collectibles & Misc** | Music discs, pottery sherds, trims and everything else |

- Click an item, then pick how many: 1, 8, 16, 32 or 64.
- Buy prices never change.
- Crafted items are priced from their ingredients, so crafting before selling is never a loss or a big win. It just saves you the trouble.
- Ores sell but aren't in the shop to buy.

### Selling

- `/sell` opens the sell menu: drop items in and press **Sell**, or press **Sell all** to sell everything sellable in your inventory (never armour or offhand).
- `/sell hand` sells the stack you're holding; `/sell all` sells your whole inventory.
- Both buttons list what each item will pay, and its market change, before you click.
- After selling, hover the chat message to see what each item paid.
- Only plain items sell: anything renamed, enchanted, damaged or holding items is left alone.
- Anything you get from a **villager** or **wandering trader** can't be sold here (it says so on the item), and nor can anything crafted from it. Trade with villagers for gear and books, and sell villager emeralds to players instead.

### The market

Sell prices are shared by the whole server and move.

- At a normal price, selling pays **35%** of the buy price.
- Selling lowers an item's price for everyone: every $2,500 sold knocks about 10% off. Normal play barely moves prices; huge farms can crash an item to 10% of normal. A big sale pays less and less as it goes.
- Lowered prices recover over time, half way back every 4 hours.
- Farmable items (mob drops, crops, ores, logs, fish) also drift up or down by up to 35% every few hours.
- **Weekly deals:** every week (Monday at midnight, server time), **6 farmable items** get a **+25% to +60%** sell bonus on top of the market price: 2 mob drops, 2 crops, 1 mined item and 1 log, so there's always a deal for how you play. The whole server is told when new deals start.
- Every item shows one sell price and one change against normal, like **+12%** or **-31%**, with the weekly deal and the market already included.

Along the bottom of `/shop`:

- **Search:** click it and type in chat, or use `/shop <words>`. It finds every item whose name has all your words.
- **Most sold:** the top 10 items by money paid out over the last 48 hours, with what a stack sells for now.
- **Market:** what's worth selling right now, in three parts:
  - **This week's deals**, with how long they last.
  - **Rising:** the 5 farmable items selling highest right now (besides the deals).
  - **Crashed:** the 5 lowest, worth holding on to until they recover.

Hover them for the list, or click to buy from it.

**Tips:** farm this week's deals, sell what's rising, spread big hauls across different items, and wait out a crash instead of dumping into it.

---

## Auction house

- `/ah list <price>` lists the item in your hand. The item leaves your inventory straight away.
- Listing below what `/sell` pays for it asks you to run the same command again first, so a typo can't give your items away.
- **Listing fee:** 2% of the price (at least $5), not refunded.
- **Sales tax:** 5% is taken from your payout when it sells.
- Listings last **48 hours**. Unsold items go to your claims in `/ah`.
- Up to **10 listings** at once, minimum price $1.

---

## Daily rewards

`/daily` once a day for free money. Claiming on days in a row builds a **streak**, and the reward grows with it:
**$250 × √(streak)**.

| Streak | 1 | 2 | 4 | 9 | 16 | 30 |
|---|---|---|---|---|---|---|
| Reward | $250 | $354 | $500 | $750 | $1,000 | $1,369 |

A new day starts at midnight server time. Miss a day and the streak starts over at 1. You get a reminder when you join.

---

## Buy orders

Buy orders work the other way round from the auction house: you say what you want and what you'll pay.

- **Place one:** `/orders create bone 640 2.5` asks for 640 bones at $2.50 each. Use `hand` for the item you're holding.
  The whole price ($1,600 here) is taken when you place the order and held until it's filled.
- **Fill one:** open `/orders`, the best prices are first. Click an order to deliver every plain matching item you
  carry (renamed, enchanted or damaged items don't count). You're paid straight away, minus **5%** tax.
- **Collect:** delivered items wait in **Your orders** until you collect them. You get a message when someone
  delivers, and a reminder when you join.
- **Cancel** an order any time: the part nobody delivered is refunded. Orders end after **7 days** and refund the same way.
- Up to **10** open orders, and up to 2,304 items per order.
- An order can't pay as much as `/shop` charges for that item: buy it there instead. Each order shows what `/sell` pays, so sellers can compare.

---

## Kits

Kits are full loadouts of overpowered **netherite** gear: a four-piece armour set, a sword, a pickaxe, an axe and one or two extras, with enchantments
past the vanilla limits. Kits are gear only: no food, torches or anything else that gets used up.
They cost a lot and are hard to get. `/kits` shows **today's kits**, each shown by its trim material, glinting. Click one to preview every piece, then buy it.

- **A few kits a day.** At midnight a new set is drawn and announced in chat. A kit never comes back two days in a row,
  so one you want can be gone for weeks. Between appearances, the auction house is the only place to find it.
- **Limited copies**, and **one copy per player** each time a kit is on sale. Each copy costs **15%** more than the one before,
  so buying early is cheaper.
- **Every piece carries its kit's name** in a bold gradient, e.g. **Lapis Sword**, **Quartz Pickaxe**, and every copy is numbered,
  e.g. "Lapis kit #3, 8 Dec 2026". Kits are named after the armour trim materials, take their colours, and their armour carries a trim in that material.
- You need a free inventory slot for every piece (8 or 9 per kit). Nothing is charged if a purchase fails.

| Tier | Gear | Price | Copies |
|---|---|---|---|
| **Rare** | Netherite | $110k to $135k | 5 each time it's on sale |
| **Epic** | Netherite | $215k to $270k | 3 each time it's on sale |
| **Legendary** | Netherite | $790k to $890k | Only a few ever. Once sold out, a Legendary only returns when an admin restocks it |

Every kit has armour, a sword, a pickaxe and an axe. Every piece is at least as good as the same piece in the kit before it, so kits only get better going up. What sets them apart:

| Kit | Tier | Built for | Extras |
|---|---|---|---|
| **Iron** | Rare | Starter: Protection III, Sharpness IV, Efficiency V | Bow (Power VI, Infinity) |
| **Lapis** | Rare | Protection IV, Sharpness V | Shield |
| **Gold** | Rare | Mining: Efficiency VI, Fortune III pickaxe, Respiration helmet | Shovel |
| **Diamond** | Epic | Protection V, Sharpness VI, Efficiency VII, Aqua Affinity and Blast Protection | Shield |
| **Emerald** | Epic | Unbreaking V, Fortune IV pickaxe, Blast Protection V | Bow (Power VII, Flame, Infinity) |
| **Copper** | Epic | Mining: Efficiency VIII, Fortune IV pickaxe, Sharpness VI | Shovel |
| **Redstone** | Legendary | PvP: Protection VII, Sharpness X; everything Copper's gear has, or better | Shield |
| **Amethyst** | Legendary | Everything Redstone has, plus Projectile Protection VI armour and a Looting V sword | Bow (Power IX, Flame, Infinity) |
| **Quartz** | Legendary | The best kit: everything Amethyst has, Unbreaking X, Efficiency X on every tool, Fortune V pickaxe | Shovel |

**Kit gear comes without Mending**, but you can add it, or any other enchantment, with books in an anvil. You can also repair or rename it there,
but a kit piece can't be used as the second item, so its enchantments never move onto other gear.
Kit gear can be sold on `/ah` or traded, but not sold with `/sell` or to buy orders. It drops when you die.

---

## Trading

- `/trade <player>` when you're within **15 blocks** of each other.
- Both put in items and money, then both press ready. A **5 second** countdown starts, and any change cancels it.
- Walking too far apart cancels the trade, and everything goes back to its owner.
- If the server stops mid-trade, your items are returned when you next join.

---

## Tokens

The **Tokens** button in `/shop` (or `/tokens`) sells fly time and wands.

- **Fly vouchers:** **1h $12,500**, **2h $24,000**, **5h $55,000**, always in stock.
  - Right-click a voucher to add its time, then `/fly` to take off. Flight works anywhere.
  - Fly time **only runs while you're in the air**, and you leave white particles at your feet.
  - Being hit by a player, or hitting one, turns flight off; so does running out. Your next fall after that doesn't hurt.
- **Wands:** right-click a chest, barrel or shulker box you can open. Each has **100 uses**; clicks that do nothing are free.

| Wand | What it does | Price | Stock per day |
|---|---|---|---|
| **Sell Wand** | Sells everything sellable inside at `/sell` prices | $20,000 | 6 |
| **Smelt Wand** | Smelts everything smeltable inside, instantly | $15,000 | 8 |
| **Condense Wand** | Crafts ingots, gems, nuggets, raw metals, coal, redstone, lapis and more into blocks | $10,000 | 10 |

- Like kits: **one of each wand per player per day**, and each copy sold today costs **10%** more than the last. Stock refills at midnight.
- Condense and smelt only touch plain stacks, so named, enchanted or damaged items are never changed.

---

## Chest shops

Sell to (or buy from) other players while you're away, at your own prices.

1. Put one of the item in a chest or barrel in **your own claim**.
2. Put a sign on the side of it and write:

| Line | Write |
|---|---|
| 1 | `[shop]` |
| 2 | `sell` (players buy from you) or `buy` (players sell to you) |
| 3 | Amount per trade, 1 to 64 |
| 4 | Price per trade, e.g. `250` or `12.50` |

- **Selling shops** sell what's in the chest; keep it stocked. **Buying shops** pay from your balance and fill the chest; keep space in it.
- Customers right-click the sign or chest and pick 1, 4, 16 or as many trades as possible. Nobody else can open, break, hopper or blow up a shop chest.
- The item floats above each shop, so you can read a row of shops at a glance.
- A **5% tax** comes off what the seller gets.
- You're told about each sale while you're online, and get a summary of what your shops made (and spent) when you join after being away.
- `/chestshops <item>` finds shops (cheapest first, with coordinates). `/chestshops mine` lists yours (up to 20).
- Break your sign or chest to close a shop. A shop also closes if its claim is lost.

---

## Coinflip

- `/coinflip <amount>` opens a flip ($10 to $1,000,000). The server announces it so others can take you on.
- 50/50, winner takes the pot minus a **5% tax**.
- Unmatched flips are refunded after **10 minutes**. You can have **3** open at once.

---

## Land claims

Claims protect your land, one whole chunk at a time. `/claim` opens a map of the chunks around you (north is up):
**green** is your land, **orange** is land you're a member of, **red** is someone else's, **gray** is the wild.
Click a gray chunk to claim it, or one of your green chunks to unclaim it.

- You start with **5 chunks**, shared between up to **3 claims**. For example, 3 chunks around your base and 2 at a farm.
- A chunk that touches one of your claims joins it; otherwise it starts a new claim. A claim must stay in one piece.
- Unclaiming gives the chunk back to spend anywhere.
- **Buy more chunks** from the map. The first extra chunk is **$2,000**, and each one after costs 5% more (25 chunks in total cost about $66K, 50 about $320K).
- You can't claim near spawn, or right next to someone else's claim.
- Walking into a claim shows whose it is above your hotbar.
- **Show borders** (or `/claim show`) outlines every claim within 4 chunks of you until you turn it off again: **green** for yours, **orange** where you're a member, **red** for anyone else's.

**Your claims** lists your claims. Click one for its settings: permissions, toggles, members, **Colour** and **Rename**
(click it and type the new name in chat, or use `/claim rename <name>` while standing in the claim).
**Colour** opens a wheel of the 16 dyes: pick one and, for everyone standing in the claim, the scoreboard's highlights (title, money, rank, quest) take that colour while values stay white, and the tab list shows the claim's name in it.

**Roles.** Each claim has its own settings:

| Role | Who | Default |
|---|---|---|
| **Owner** | You | Everything, always |
| **Member** | Players you add | Everything except settings |
| **Visitor** | Everyone else | Doors, buttons, levers and pressure plates |

You can turn every permission on or off for members and visitors separately: breaking, placing, containers, doors,
buttons, crafting stations, animals, spawner mobs, and homes and warps. **Public farm:** let visitors kill spawner mobs
and use buttons, while your chests and blocks stay locked.

**Claim toggles** (all off by default): **PvP**, **explosions**, **fire spread** and **mob griefing**.

**Always protected:** pistons can't push or pull blocks across a claim edge, water and lava don't flow in, hoppers
can't pull items out, dispensers can't fire into a claim, and arrows can't press buttons or light TNT without permission.
Natural hostile mobs can always be killed anywhere.

Add members from the **Members** button, or with `/claim add <player>` while standing in the claim.

- Homes and player warps can only be set in a claim if your role there has **Set homes and warps**. Visiting is always fine.
- The scoreboard's and tab list's **Claim** line shows the name of the claim you're in, or Wilderness.
- `/rtp` never lands you in a claim.
- **Expiry:** if you're offline for **30 days**, your claims are removed and the land becomes wild. Your chunk balance stays.
- Spawn is a server claim.

---

## Homes and warps

- **Warmup:** every teleport (`/home`, `/spawn`, `/rtp`, `/pwarp`, `/tpa`, `/back`) waits **3 seconds**. Moving or taking damage cancels it.
- **Combat:** hitting or being hit by a player puts you both **in combat for 15 seconds** (shown above your hotbar).
  - You can't teleport while in combat.
  - **Logging out in combat kills you** and drops your items. Being kicked doesn't count.
  - Hits blocked by a claim's PvP setting don't count.
- **Back:** `/back` takes you to where you last died, once. It's forgotten on a server restart.
- **AFK:** after **5 minutes** without looking around, chatting, using commands or clicking, you're marked AFK in chat and the tab list. Water streams and minecart loops don't keep you active.
- **Spawn:** `/spawn` takes you back to the world spawn.
- **Random teleport:** `/rtp` drops you on safe ground **500 to 5,000 blocks** from spawn, never in water, lava or a tree. Once every **5 minutes**.
- **Homes:** up to **5**. `/sethome` with a name you already use moves that home.
- **Player warps:** anyone can make a public warp.
  - Creating one costs **$500**. You pick a name and an icon. Up to **2** per player.
  - **Featured spots:** **7** spots at the top of `/pwarp`, **$10,000** for **7 days**. Buying again extends your time.
  - Warps show how many visits they've had.

---

## Quests

Every day at midnight (server time) a new set of quests goes up in `/quests`, the same for everyone. Unfinished quests reset too, so the menu shows how long is left.

- **3 easy, 3 medium and 2 hard** quests each day: kill mobs, break blocks, harvest crops, walk or fish.
- Pick **one at a time**. Its progress shows on your scoreboard and above your hotbar.
- Finish it for the reward, then pick another. Each quest can be done once a day.
- **Abandon** a quest from the menu to switch, but its progress is lost.

| Difficulty | Reward |
|---|---|
| Easy (~15-20 min) | $500 |
| Medium (~30-40 min) | $1,500 + 2 diamonds |
| Hard (~1 hour) | $5,000 + 4 diamonds, announced to the server |

**Kill quests** are for spawner mobs, and each one also gives **a spawner of that mob**:

| Difficulty | Kill quests |
|---|---|
| Easy | 150 zombies, skeletons or spiders |
| Medium | 250 creepers, endermen or blazes |
| Hard | 500 creepers or blazes |

They're sized for one spawner's mobs over the quest's time, so a bigger stack finishes faster.

Only fair progress counts: blocks you placed yourself don't count as broken, only fully grown crops count as harvested, and kill quests count every kill you make, spawner mobs included (a x25 stack counts as 25).

---

## Skills

Skills level up as you play, with no level cap. Bonuses grow until level **100** and stay at full strength after that. Not every action gives XP, but when it does it's a bigger chunk. What you do matters: diamonds give far more Mining XP than stone.

| Skill | How to train | Bonus (at level 100) |
|---|---|---|
| Mining | Mine stone and ores | Extra ore drops that build up with level (about Fortune III at max), not with Silk Touch. Level 25 **Blast Mining**: TNT you light drops ores double, makes stone vanish and hurts you half as much |
| Woodcutting | Chop logs | Double logs. Level 10 **Leaf Blower**: axes break leaves instantly. Level 35 **Knock on Wood**: Tree Feller clears the leaves too |
| Excavation | Dig dirt, sand and gravel | Rare finds: diamonds, emeralds, nuggets, name tags. Level 10: double drops |
| Herbalism | Harvest fully grown crops | Double harvests. Level 10 **Green Thumb**: crops replant themselves, every time by level 50. Level 20 **Farmer's Diet**: crop food fills more hunger. Level 35 **Hylian Luck**: grass, flowers and bushes sometimes drop emeralds, nuggets or seeds |
| Fishing | Catch things (treasure is worth more) | Fish bite up to 50% faster, and some catches come in doubled. **Treasure Hunter**: up to 1 catch in 10 also brings up treasure (iron, gold, lapis, bottles o' enchanting; emeralds and saddles from 25; diamonds from 50; heart of the sea and netherite scrap from 75). Level 15 **Shake**: reeling in a hooked mob can shake a drop loose (not spawner mobs). Level 20 **Fisherman's Diet**: fish fill more hunger. Level 25 **Ice Fishing**: right-click ice over water with a rod to open a hole |
| Swords | Kill mobs with a sword, spear or trident | Up to +30% damage. **Rupture**: some hits make the target bleed. Level 20 **Counter Attack**: holding a sword, some melee hits you take are half returned. Level 50 **Stab**: +1 heart per hit |
| Axes | Kill mobs with an axe or mace | Up to +30% damage. **Critical Strikes**: some axe hits do double damage (x1.5 to players; not maces). Level 25 **Armor Impact**: wears armour faster. Level 35 **Greater Impact**: big knockback and extra damage |
| Unarmed | Punch mobs and players | Up to +3 hearts of fist damage. Level 20 **Arrow Deflect**: with an empty hand, some arrows bounce off. Level 25 **Disarm**: punching a player can knock their held item into their inventory (never onto the floor). Level 50 **Iron Grip**: resist disarming |
| Archery | Hit with arrows | Up to +30% arrow damage, up to 3 shots in 10 don't use the arrow, and long shots give up to double XP. Level 25 **Daze**: some hits on players cause nausea and slowness and do extra damage |
| Acrobatics | Take fall damage | Up to 50% less fall damage, and up to 1 fall in 10 taken with no damage. Level 10 **Graceful Roll**: sneak as you land to roll twice as often. Level 20 **Dodge**: some melee and arrow hits do half damage |
| Endurance | Take damage and survive | +1 max heart every 25 levels (up to +4) |
| Repair | Right-click an **iron block** holding damaged gear; one of its material (from your inventory) is used | Each material restores 25% of the durability, up to 50% with **Repair Mastery**. **Super Repair**: up to 3 in 10 repairs count double. **Arcane Forging**: repairing enchanted gear has a 40% chance (10% at level 100) of one enchantment dropping a level. No "Too expensive" limit, unlike the anvil |
| Salvage | Right-click a **gold block** holding plain gear (not enchanted, renamed or kit gear) | Breaks it into its material: half of the recipe from undamaged gear, all of it at level 100 (less if worn). Netherite gear gives up to 4 netherite scrap |

**Abilities.** From level 5, the gathering skills have an active ability, like mcMMO's. Right-click with the tool (not sneaking) to ready it, then start breaking or hit a mob within 4 seconds. An axe readies both of its abilities: chopping a log starts Tree Feller, hitting a mob starts Skull Splitter.

| Tool | Ability | What it does |
|---|---|---|
| Pickaxe | **Super Breaker** | Haste III and more ore drops: x1.1 at level 5, x2 at 50, x3 at 100 |
| Axe | **Tree Feller** | Every log you chop fells the whole tree (up to 64 logs; each log wears the axe, and claims are respected) |
| Shovel | **Giga Drill Breaker** | Haste III and more rare finds, growing to three times as often at level 100 |
| Hoe | **Green Terra** | Every crop replants, and crops drop more, growing to triple at level 100 |
| Sword | **Serrated Strikes** | Hostile mobs near your target take half the hit too, and bleed |
| Axe (on a mob) | **Skull Splitter** | Hostile mobs near your target take half the hit too |
| Empty hand | **Berserk** | +50% fist damage; dirt, sand, gravel, leaves, wool and glass break instantly |

Area hits, bleeding, Daze and Disarm only affect players where PvP is allowed. An ability lasts 2 seconds plus 1 per 5 levels (up to 20), then needs 4 minutes to recharge. You're told when it wears off and when it's ready again. `/skills abilities` turns readying off if right-clicking with tools gets in your way.

- `/skills` shows every skill; click one for its bonuses, what each does, and the level it unlocks at.
- Your **power level** is all your skill levels added up. `/skills top` ranks everyone by it, `/skills top <skill>` by one skill, and `/skills <player>` shows someone else's skills.
- Brawler, Farming and Combat were renamed Unarmed, Herbalism and Swords + Axes. Combat's XP went to both Swords and Axes.

**No luck involved.** Skill bonuses build up steadily instead of being rolled for. At level 10 Mining, every ore mined adds 0.12 of an extra drop, so you get one extra ore every 8 or 9 ores, every time. Higher levels fill the meter faster. The same goes for double logs and crops, double catches, saved arrows, rolls, tree feller and rare finds.

- A boss bar shows your XP as you earn it.
- Hitting levels 10, 25, 50, 75, 100, 150 and 200 is announced in chat.
- Mobs from spawners give half Swords/Axes XP. A stacked mob gives more for its size (x10 gives 5.6x, x100 gives 32x), up to the per-minute XP cap.
- Endurance ignores falls, cactus, suffocation, drowning and starving, so it can't be AFK-farmed.

---

## Spawners

- Buy spawners in `/shop`, from **$1,000** (zombie, pillager, zombified piglin) to **$390,000** (evoker). One spawner pays for itself in about 8 hours of farming. More of the same mob pay back slower, because everyone selling the same drop lowers its price.
- **Stacking:** place a spawner next to one of the same mob to stack them, up to **64**. The stack shows a label like "Zombie Spawner x5".
- **Picking up:** you need a **Silk Touch** pickaxe. Breaking takes the whole stack; **sneak-break** takes one.
- Natural dungeon spawners can be picked up with Silk Touch too, but don't stack.
- **Mob stacking:** mobs from placed spawners merge into one mob (up to 200 within 8 blocks). Stacked mobs don't walk or attack, but water and gravity still move them into your kill chamber. A stack is tougher than one mob but not as tough as all of them (x10 has 2x health, x100 has 4x). Killing it kills the whole stack, with all their drops.
- **Spawner mobs only drop what `/sell` buys:** bones and arrows from skeletons, but no bows, armour or other gear.
- **Spawner types:** chicken, zombie, spider, cave spider, skeleton, creeper, slime, sheep, pig, blaze, enderman, cow, squid, zombified piglin, rabbit, magma cube, guardian, witch, villager, iron golem, pillager, vindicator, wither skeleton and evoker.
  - **Villager** spawners drop an **emerald** a quarter of the time, plus **5% per Looting level** on your weapon (40% with Looting III). You can't trade with their villagers.
  - **Squid** and **guardian** spawners need water to spawn their mobs.
  - **Evoker** spawners drop a **totem of undying** from every mob, and **wither skeleton** spawners drop skulls (2.5% a mob), so they're the priciest spawners.

---

## Name tags

Tags change how your name shows in **chat, the tab list and the scoreboard**, for example `[★ rich] peppergranule`.

### Making a tag

1. `/tag` → **Create a tag**.
2. Choose any of:
   - **Name:** shown as `[name]` before your username. Click it and type the name in chat (1–16 letters, numbers, spaces or `_-!?.'&+`), or type `cancel`.
   - **Icon:** ★ ♥ ☀ ☾ ⚔ ♦ ⚡ ♪ ☘ ♛
   - **Bold**
   - **Gradient:** one colour sweep across your tag and name. There are 25 to pick from, pastel, warm, cold and vibrant (rainbow included).
3. Every option shows a live preview. **Buy** it for **$25,000**.

### Wearing and trading

- You get the tag as a **name tag item**. Right-click it to wear it.
- Wearing a new tag gives your old one back as an item, so you never lose a tag.
- Tags can be sold on `/ah` and swapped in `/trade`, but not `/sell`. Every copy costs the full price to make, so rare-looking tags are worth something. Start a tag market.
- `/tag` → **Edit your tag** changes the tag you're wearing for **$5,000**.
- `/tag` → **Take off your tag** puts it back in your inventory.
- Tag items never rename mobs.

---

## Events

Admins run events for holidays and weekends, like Christmas. While one runs it's announced in chat,
shown at the top of the scoreboard, and boosts **sell prices** (`/sell`, the sell menu and the Sell Wand) and/or **skill XP**,
e.g. "Christmas: 2x sell prices, 2x skill XP". The skill XP limit per minute grows with the boost too.

Admin: `/admin event <name> <sell multiplier> <xp multiplier>` starts one (a multiplier of 1 leaves that part alone,
up to 10x), `/admin event` shows it, `/admin event stop` ends it. It keeps running through restarts.

---

## Admin commands

Everything is under `/admin` (permission `smpcore.admin`, ops by default). `/admin` alone lists it all, and tab completes.

| Command | What it does |
|---|---|
| `/admin eco give\|take\|set <player> <amount>` | Change a balance |
| `/admin eco stats [day\|week\|month\|all]` | Where money came from and went |
| `/admin log <player> [count]` | A player's latest money movements (default 20), for scam reports |
| `/admin event ...` | Start or stop an event (see Events) |
| `/admin kit give\|restock\|clear\|reroll` | Give a kit, restock a Legendary, reset serials, redraw today's kits |
| `/admin tokens give\|restock\|fly` | Give vouchers or wands, restock wands, change fly time |
| `/admin claim spawn\|unclaim\|delete\|settings\|info` | Acts on the chunk you stand in |
| `/admin tag remove <player>` | Takes off and destroys their worn tag |
| `/admin ah cancel <player>` | Takes down all their listings; the items go to their `/ah` claims |
| `/admin order cancel <player>` | Cancels their buy orders and refunds the unspent money |
| `/admin chestshop remove <player>` | Closes all their chest shops (the chests keep their items) |
| `/admin skill set <player> <skill> <level>` / `reset <player>` | Fix a skill level, or reset all to 0 |
| `/admin spawner give <player> <mob> [amount]` | Give spawners |
| `/admin quest reset <player>` | Lets them do this period's quests again |

Admins can also delete any player warp with `/pwarp delete`. `smpcore.claims.bypass` (not given to ops) lets you build in any claim.
Every admin action is written to the console log.

---

## Config files (admins)

`plugins/SMPCore/` holds the server's copies of `kits.yml`, `quests.yml`, `skills.yml`, `shop.yml`, `prices.yml`, `spawners.yml`, `tokens.yml`, `tags.yml` and `claims.yml`.

- **Never edited:** a new SMPCore version replaces it with its own on startup, and logs "Updated kits.yml...". No need to delete anything when you update.
- **Edited by you:** it's kept as it is. Settings added in a new version still apply from the plugin's defaults (except `kits.yml` and `shop.yml`, which are used exactly as written). To get the new version's file, delete yours and restart.
- `config.yml` is never replaced; new settings and renamed lines are added to it on startup.

---

## Discord

The server is linked to Discord. Joins, leaves and in-game chat show up in the main channel, and every money
transfer (sales, purchases, payments, kits) is posted to the economy log channel, so the economy is out in the open.
Messages typed in the main channel show in game chat as **Discord Name: message**.

---

## Rules of the economy

- Money and items always move all-or-nothing: a trade, sale or purchase either fully happens or doesn't happen at all.
- Anything you list, bet or order is held by the server until it's sold, filled, cancelled, expires or is returned.
- Every money and item transfer is logged.
