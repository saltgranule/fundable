# SMPCore

One Paper plugin for an economy SMP: shop, sell, auction house, trade, coinflip, skills, stacked spawners, scoreboard.
The full design is in [PLAN.md](PLAN.md). Build in the phase order listed there, one phase per commit series.

## Stack
- Paper 26.3, Java 25, Gradle (Kotlin DSL)
- SQLite: one connection, writes queued on a single DB thread (`core/Database`). sqlite-jdbc is loaded by Paper via `libraries:` in plugin.yml, so there's no shaded jar.
- Vault and PlaceholderAPI as soft dependencies
- Messages use MiniMessage (`sendRichMessage` + `Placeholder.unparsed` for player input)
- Money is a `long` of cents everywhere; `Money.parse` / `Money.format` convert.

## Build
- Claude builds the plugin, not the user: after every change, run `./gradlew build` (compiles + runs tests) and fix any failure before committing.
- Report the jar's full path to the user: `build/libs/SMPCore-<version>.jar`, ready to drop into `plugins/`.
- `localserver/` is the user's Paper 26.3 test server (gitignored). The build copies the jar into `localserver/plugins` automatically.
- After building, start it headless (`java -jar server.jar nogui` with commands piped to stdin), check the SMPCore startup lines for warnings/errors, try console commands, then `stop`. GUIs and player-only commands need the user in-game.
- `localserver/plugins/SMPCore/*.yml` are the server's copies. On startup `core/DefaultFiles` replaces a copy nobody edited with the jar's version (fingerprints in `shipped-defaults.txt` and `shipped-history.txt`); edited copies are kept, so delete one to reset it. config.yml isn't covered: it uses migrations in `SMPCore.onEnable`.

## Working rules
- Ponytail mode: smallest change that fully solves the task. No speculative abstractions, options or "for later" code.
- One feature = one package under `src/main/java/.../<feature>/` (see PLAN.md §11). Shared code goes in `core/` or `gui/` only when two features need it.
- Tunable numbers (prices, taxes, XP curves, limits) live in YAML config, not in code.
- Comments only explain *why*.
- Shop prices: only raw materials go in `prices.yml`; crafted items are priced from recipes by `PriceCalculator`. Don't hand-price crafted items unless they have no recipe.
- Feature config files (e.g. `skills.yml`) load with `SMPCore.loadWithDefaults`, so keys missing from a server's copy fall back to the jar. Config patterns like `*_ORE` go through `core/Materials`.
- UI colours are pastel orange and whites, as hex (never named colours): orange `#ffa95e` (money, highlights), light orange `#ffcf9e` (clickable actions), white `#ffffff` (values), off-white `#ececec` (body text), gray `#b5b5b5` (hints). Red `#ff6e6e` and green `#6fdc8c` only for errors/success and yes/no states. No decorative symbols. Button names and headings are bold; menu titles are forced dark by `Menu`.
- GUIs extend `gui/Menu`; button actions run next tick via `MenuListener`. Any menu that accepts items must return them in `close()`.

## Never cut
- **Money and items move atomically.** Every balance change goes through `EconomyService`; every item/money transfer is all-or-nothing.
- **Escrow first.** Items and money leave the player when listed/offered, and are returned on cancel, quit, expiry or crash.
- **Server is the authority.** Validate every command argument and GUI click server-side; never trust the clicked item.
- **No main-thread database I/O.**
- **Audit log** every money and item transfer.
- Money/escrow logic ships with a small test.

## Git
- Remote: https://github.com/saltgranule/fundable
- Small, focused commits with a clear message.
- Always commit and push to `main` once a change builds and its tests pass. Don't ask first, and don't leave finished work uncommitted. If a git command fails, retry it before ending the turn and tell the user exactly what isn't committed.
