# Gemstone Profit Tracker (Fabric, Minecraft 26.3)

A client-side Fabric mod for Hypixel SkyBlock. It tracks **Fine** and **Flawless** Bazaar prices for
**Amber, Sapphire, Jade and Amethyst** using the Coflnet API, and tells you which gemstone is most
profitable to mine. It also tells you whether to sell Fine gemstones directly or craft 80 of them into
a Flawless gemstone first.

| | |
|---|---|
| Minecraft | 26.3 (unobfuscated: Mojang names, so there is no mappings line) |
| Java | 25 |
| Fabric Loader | 0.20.1 |
| Fabric API | 0.169.0+26.3 |
| Loom | 1.19.7 (`net.fabricmc.fabric-loom`) |
| Gradle | 9.9.3 (wrapper included) |

## Build

```bash
./gradlew build
```

The jar is written to `build/libs/gemstone-tracker-1.0.0.jar`. Put it in `.minecraft/mods` together
with Fabric API.

## Features

- **Price fetching:** the mod fetches all 8 tags in order on one background thread. It fetches once at
  startup, again every 60 minutes, and whenever you run `/tracker refresh` or press the editor's
  Refresh button. A sliding-window limiter caps requests at 25 per 10 s with at least 400 ms
  between them, which stays under Coflnet's limit of 30 per 10 s. On HTTP 429 or 5xx the mod waits
  for the time given in `Retry-After` and tries again.
  Endpoint: `https://sky.coflnet.com/api/bazaar/{TAG}/snapshot`.
- **Normalisation:** a Flawless price is divided by 80, so every value is in **coins per Fine
  gemstone**. The mod subtracts Bazaar tax (default 1.25%) from every value.
  - **Insta-Sell** uses `sellPrice`, the top buy order.
  - **Sell Offer** uses `buyPrice`, the lowest sell offer, which is what a new offer lists at.
- **HUD:** in the style of SkyHanni trackers. It has no background, drop-shadow text in the active
  font, and player-head icons that use Hypixel's original Base64 skull textures for the gemstones. It
  ranks the gems and shows the leader's lead over second place, in coins and as a percentage.
- **`/compare`:** prints Fine vs. Flawless ÷ 80 for each gem in chat, for both Insta-Sell and Sell
  Offer, with tax already taken off. For each one it says *Craft Flawless* or *Sell Fine* and by
  how much, per Fine and per 80. It ends with the best gem to mine for each price mode.
- **`/tracker`:** opens the editor.
  - Drag the HUD to move it, scroll over it to change its size (0.5×–3×), and right-click it to
    reset the size.
  - Buttons switch Fine/Flawless, Insta-Sell/Sell Offer, Compact/Detailed, Short/Full numbers and
    0–2 decimal places. There are also Refresh, Reset Position and Done buttons.
- **Windowed scaling:** the HUD position is saved as a fraction (0.0–1.0) of
  `Window.getGuiScaledWidth()/getGuiScaledHeight()`, and is kept inside the screen. It stays in the
  same place at every GUI Scale and window size.

### Commands

| Command | What it does |
|---|---|
| `/tracker` | Opens the HUD editor |
| `/tracker refresh` | Fetches all 8 prices now |
| `/tracker toggle` | Shows or hides the HUD |
| `/tracker tax <percent>` | Sets the Bazaar tax: 1.25 by default, lower with the Bazaar Flipper upgrade |
| `/compare` | Prints the Fine vs. Flawless breakdown in chat |

### Config: `config/gemtracker.json`

```json
{
  "enabled": true,
  "hudX": 0.01, "hudY": 0.25, "scale": 1.0,
  "displayTier": "FINE", "priceMode": "INSTA_SELL",
  "compact": false, "shortNumbers": true, "decimals": 1,
  "taxPercent": 1.25
}
```

## Layout

```
dev.gemtracker
├── GemTrackerClient        entrypoint: HUD layer, commands, tick hook, starts the fetcher
├── config/GemTrackerConfig JSON config (Gson), position stored as fractions of the screen
├── data/Gemstone           gem enum, item tags, player-head icon from the Base64 skin texture
├── data/BazaarPrice        snapshot record + Insta-Sell / Sell Offer modes
├── data/PriceFetcher       async, rate-limited, retrying Coflnet client
├── data/ProfitCalculator   per-Fine normalisation, tax, ranking, Fine vs. Flawless comparison
├── data/NumberFormatter    36.5M / 27,344.2 formatting
├── hud/GemHud              layout and drawing (shared by the HUD and the editor preview)
├── hud/HudEditorScreen     /tracker editor
└── command/GemCommands     /tracker, /compare
```
