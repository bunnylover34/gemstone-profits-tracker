# Mining Price Comparison (Fabric, Minecraft 26.2 / 26.3)

A client-side Fabric mod for Hypixel SkyBlock that compares Bazaar prices using the Coflnet API, with a
HUD titled **"MF Gems Price Comparison"** or **"Dwarven Metals Price Comparison"** depending on what you
have selected.

| Category | Items | Lower tier → upper tier |
|---|---|---|
| **MF Gems** | Amber, Sapphire, Jade, Amethyst | Fine → Flawless (80 Fine = 1 Flawless, instant craft) |
| **Dwarven Metals** | Umber, Tungsten | Enchanted → Refined (160 Enchanted = 1 Refined, 1 hour in the Forge) |

| | 26.3 | 26.2 |
|---|---|---|
| Fabric API | 0.169.0+26.3 | 0.161.1+26.2 |
| Fabric Loader | 0.20.1 | 0.20.1 |
| Java | 25 | 25 |

Minecraft 26.x is unobfuscated (it already uses Mojang's names), so there is no mappings line. The build
uses Loom 1.19.7 (`net.fabricmc.fabric-loom`) and Gradle 9.9.3 (wrapper included).

## Download

Prebuilt jars are on the [Releases page](https://github.com/bunnylover34/gemstone-profits-tracker/releases).
Download the jar that matches your Minecraft version and put it in `.minecraft/mods` together with the
matching Fabric API.

## Build

```bash
./gradlew build            # Minecraft 26.3 (default)
```

```bash
./gradlew build -Pmc=26.2  # Minecraft 26.2
```

```bash
./build-all.sh             # both, into dist/
```

Each build writes `build/libs/mining-price-comparison-1.1.0+<mc>.jar`. The settings for each version are in
`versions/<mc>.properties`. Each version needs its own jar because some constants differ between them.
For example, 26.2 numbers mouse buttons left = 0 and right = 1, while 26.3 uses left = 1 and
right = 3. Java copies these values into the compiled classes.

## Features

- **Price fetching:** all 12 tags (6 items x 2 tiers) are fetched in order on one background thread at
  startup, every 60 minutes, and on demand with `/tracker refresh`. A sliding-window limiter caps
  requests at 25 per 10 s, under Coflnet's limit of 30 per 10 s. Endpoint:
  `https://sky.coflnet.com/api/bazaar/{TAG}/snapshot`.
- **Normalisation:** every value is **coins per lower-tier unit** (per Fine, per Enchanted), after
  Bazaar tax (default 1.25%). An upper-tier price is divided by the ratio (80 or 160).
  - **Insta-Sell** uses `sellPrice`; **Sell Offer** uses `buyPrice`.
- **Three bases** (button in the editor):
  - **Lower:** sell everything as Fine / Enchanted.
  - **Upper:** convert everything to Flawless / Refined and sell that.
  - **Keys (metals):** forge keys from 192 Enchanted + a Bejeweled Handle.
- **Hybrid metal:** a third metal next to Umber and Tungsten (panel, `/compare`, counter) for people who
  mine both: every value is a blend of the two at your Umber/Tungsten split. By default the split is
  measured from what you actually collected; `/tracker hybrid <0-100>` fixes it, `/tracker hybrid auto`
  goes back to measuring.
- **HUD:** no background, drop-shadowed text in the active font, and player-head icons with Hypixel's
  original skull textures. It ranks the items and shows the leader's lead in coins and as a
  percentage. Detailed mode also shows the other price mode and the other two bases.
- **`/compare [gems|metals]`:** prints lower vs. upper tier for each item and price mode in chat, with a
  verdict and hover details. It ends with the best item to mine.
- **`/tracker`:** opens the editor to drag the HUD, scroll to scale it, and change the category, basis,
  price mode, hybrid mix, compact mode, number format and decimals.
- **`/suggest <item>`:** should you sell or hold? Works for any Bazaar item, such as `fine_jade`,
  `flawless_amber`, `refined_umber` or `enchanted_tungsten`, with tab completion. It shows:
  - the current price, its change over 24h and against the 30-day average
  - 24h, 7d, 30d and 90d averages, and the 30-day peak (when it happened) and low
  - the mayor and minister, whether a mining perk such as Cole's Mining Fiesta is raising supply, when
    the next mayor takes office, and who is leading the election (hover for perks and upcoming events)
  - a quick SELL NOW / HOLD / SELL LATER read based on those numbers

  With a Claude (or free Gemini) API key, the AI also gets the 90-day and 7-day history, the perks, the election
  and the calendar. It can search the web for patch notes and news, then explains the likely
  **reason for the peak**, says **when to sell** if not now, and links its sources.
- **Items-per-hour counter:** a separate, clean HUD element with no title, one line per item, like
  `[icon] 3.9k Ench Umber/h`. Metals are in Enchanted units and gems in Fine units (raw items are
  converted: 160 raw = 1 Enchanted, 80 Rough = 1 Flawed, and so on). Amounts come from Hypixel's
  `[Sacks]` chat messages, and the clock only runs while you mine: it stops 5 seconds after you last
  hit a block (15 seconds inside a Glacite Mineshaft) and restarts when you mine or a drop arrives.
  Items that land straight in your inventory (mineshaft mob drops, corpse loot) are counted too. To avoid
  spikes, the rate uses at least a 30-second window, and any single gain above 5,000 Enchanted/Fine
  units is ignored as a bulk transfer; an item leaving and returning within 5s is not counted as a drop.
  Drag it separately in `/tracker`. It stays hidden until something has been collected.
- **Price outlook:** `/suggest <item>` now ends its data block with an **Outlook** (STABLE / RISE / DROP /
  HEAVY DROP) and the signals behind it: distance from the 30d average, 24h momentum, trend, sell volume
  (supply), mining mayor perks, upcoming mayor change and Mining Fiesta. With an AI key it adds its own
  outlook. `/suggest metals` gives one line per Enchanted, Refined and Key for both metals (hover for the
  reasons). It is a heuristic from market data, not a guarantee.
- **Saved averages:** the counter's totals and mining time are saved to `config/gemtracker-rates.json`
  and never reset on their own, so the rate is a lifetime average (gems and metals each use their own mining
  time). Use `/resetrates` after a gear upgrade. Lines only appear once you have collected that item in the
  current session. Umber and Tungsten lines show your split, `12.3k Ench Umber/h 62%`, plus a Hybrid line
  with both combined; MF gems show as `Fine <Gem>/h` when mined.
- **Auto-compactors:** sack messages are read as a net change (added minus removed), so raw Umber that a
  compactor turns into Enchanted isn't counted twice. `/tracker counter debug` prints the net per message.
- **Money per hour:** a plain white `<coins>/h` line (no title, no icon) that turns the counter's rates
  into coins. Choose the value form (*Enchanted*, *Refined* or *Keys*) and the price (*Sell Offer* or
  *Insta-Sell*) in settings or with `/tracker money form <enchanted|refined|keys>`,
  `/tracker money price <insta|offer>`, `/tracker money show <inventory|menus|always>`,
  `/tracker money toggle`. Bazaar tax is applied. Draggable separately in `/tracker`.
- **Keys:** for Umber and Tungsten the comparison is now three-way, Enchanted vs Refined (/160) vs Keys.
  A key is forged from 192 Enchanted plus 1 Bejeweled Handle (handle bought at instant-buy). Keys are
  also a Basis in the panel.
- **Settings screen** (three tabs: Panel / Counters / General): `/tracker settings` (or **Settings...** in the editor) opens a vanilla-style screen
  with every switch in one place: panel and counter on/off, items, basis, price mode, layout, hybrid
  mix, number format, decimals, Bazaar tax, and AI web search.
- **Each element has its own "Show" setting:** *Inventory* (only while your inventory is open),
  *Menus* (inventory plus chests and SkyBlock menus such as the Bazaar) or *Always*. The comparison
  panel defaults to Inventory and the counter to Always. Also available as
  `/tracker show <inventory|menus|always>` and `/tracker counter show <inventory|menus|always>`.
- **Windowed scaling:** the HUD position is stored as a fraction (0.0-1.0) of the GUI-scaled window, so it
  stays in the same place at any GUI scale or window size.

> The counter needs sack notifications to be on in SkyBlock settings so the `[Sacks]` messages appear.
> Whether you are in a mineshaft is read from the tab list's `Area:` line.

> **Refined metals** need Umber III / Tungsten III and HotM 7, and the Forge takes an hour per Refined
> item. The numbers show the price difference only, not forge time or slots.

### Commands

| Command | What it does |
|---|---|
| `/tracker` | Opens the HUD editor |
| `/tracker refresh` | Fetches all prices now |
| `/tracker settings` | Opens the settings screen |
| `/tracker toggle` | Shows or hides the HUD |
| `/tracker counter <toggle\|reset\|debug>` | Turns the counter on/off, resets it, or prints what it reads (sack messages, area) |
| `/tracker counter show <inventory\|menus\|always>` | Where the counter appears (default: always) |
| `/tracker show <inventory\|menus\|always>` | Where the HUD appears (default: only in your inventory) |
| `/tracker category <gems\|metals>` | Switches between MF Gems and Dwarven Metals |
| `/tracker hybrid <auto\|0-100>` | Umber share of the Hybrid metal (default: your measured split) |
| `/resetrates` | Clear the saved per-hour averages (e.g. after a gear upgrade) |
| `/tracker tax <percent>` | Sets the Bazaar tax (default 1.25) |
| `/compare [gems\|metals]` | Prints the lower vs. upper tier breakdown in chat |
| `/suggest <item>` | Price stats, peak, mayor and events, and a sell/hold verdict |
| `/api claude <key>` | Saves an Anthropic API key from [console.anthropic.com](https://console.anthropic.com/settings/keys) (billed per use, a few cents per `/suggest`) |
| `/api gemini <key>` | Saves a free Gemini key from [aistudio.google.com/apikey](https://aistudio.google.com/apikey) |
| `/api <key>` | Same, picking the provider from the key's prefix (`sk-ant-` or `AIza`) |
| `/api use <claude\|gemini>` | Chooses which one answers (Claude is the default if it has a key) |
| `/api status` / `/api clear [claude\|gemini]` | Shows masked keys and settings / removes keys |
| `/api model <name>` | Model for the provider in use (defaults `claude-sonnet-5-5` and `gemini-flash-latest`) |
| `/api search <on\|off>` | Lets the AI search the web (default on; falls back automatically if refused) |

**About the API key:** `/api` is a client command, so the key never goes to the server you're on. It
is stored only in `config/gemtracker-ai.json` (both providers' keys), kept apart from the main config so you can share
`gemtracker.json` safely, and chat only ever shows it masked. The AI's answer is an AI estimate, not
a guarantee.

### Config: `config/gemtracker.json`

```json
{
  "enabled": true, "visibility": "INVENTORY",
  "counterEnabled": true, "counterVisibility": "ALWAYS", "counterX": 0.01, "counterY": 0.60, "counterScale": 1.0,
  "hudX": 0.01, "hudY": 0.25, "scale": 1.0,
  "category": "MF_GEMS", "basis": "LOW", "hybridUmber": 50, "hybridAuto": true,
  "priceMode": "INSTA_SELL",
  "compact": false, "shortNumbers": true, "decimals": 1,
  "taxPercent": 1.25
}
```

## Layout

```
dev.gemtracker
├── GemTrackerClient        entrypoint: HUD layer, commands, tick hook, starts the fetcher
├── config/GemTrackerConfig JSON config (Gson), position stored as fractions of the screen
├── data/Category           MF Gems / Dwarven Metals and their conversion ratios
├── data/Commodity          the six items, item tags, player-head icons from Base64 skin textures
├── data/Basis, Tier        lower / upper / keys, and the two tiers of an item
├── data/BazaarPrice        snapshot record + Insta-Sell / Sell Offer modes
├── data/PriceFetcher       async, rate-limited, retrying Coflnet client
├── data/ProfitCalculator   per-Fine normalisation, tax, ranking, Fine vs. Flawless comparison
├── data/NumberFormatter    36.5M / 27,344.2 formatting
├── hud/GemHud              layout and drawing (shared by the HUD and the editor preview)
├── hud/HudEditorScreen     /tracker editor
├── track/SackParser        reads [Sacks] chat messages and converts items to Enchanted / Fine units
├── track/MiningCounter     items per hour, with the mining-activity clock and mineshaft timeout
├── hud/CounterHud          the clean counter element
├── hud/SettingsScreen      vanilla-style settings screen (cycle buttons)
├── hud/Visibility          inventory / menus / always
├── suggest/PriceHistory    Coflnet 7-day (2h) + 90-day (daily) history, averages, peaks
├── suggest/ElectionInfo    Hypixel mayor / minister / election, mining-perk detection
├── suggest/SkyblockCalendar SkyBlock date maths: mayor change, festivals
├── suggest/AiClient        provider interface; ClaudeClient (Messages API) and GeminiClient
│                           both support optional web search with automatic fallback
├── suggest/SuggestionService the /suggest pipeline, quick read, prompt, answer parsing
├── command/GemCommands     /tracker, /compare
└── command/SuggestCommands /suggest, /api
```
