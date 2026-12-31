# ZArchive

**ZArchive** searches South African Magic: The Gathering stores for card singles — all at once, in one place. Paste a list of cards you need, hit search, and see what's in stock and at what price across every supported SA store. Includes an order optimiser that tells you the cheapest buying plan and how to cover your list from the fewest shops.

Available on **Windows**, **macOS**, and **Android**, with optional sync across all of them via your own Google Drive.

> **Store owner?** If you'd like your store added or removed from ZArchive, please [open a GitHub Issue](https://github.com/IcarusComplex/zarchive/issues/new) with the label **`store-request`** and include your store's name and URL. I'll get back to you there.

---

## Download & Install

Go to the [**Releases page**](https://github.com/IcarusComplex/zarchive/releases) and download the file for your platform from the latest **Stable** release (zip for Windows/macOS, APK for Android).

### Windows

1. Download `ZArchive-windows-x64-<version>.zip`.
2. Right-click it → **Extract All…** → choose a destination (Desktop or Documents works well).
3. Open the extracted `ZArchive` folder and double-click **ZArchive.exe**.

Keep everything inside the `ZArchive` folder together — the `.exe` needs the `app\` and `runtime\` folders next to it. You can move or rename the folder freely; it's fully self-contained.

#### First launch — Windows SmartScreen

Because ZArchive is not commercially code-signed, Windows shows a "Windows protected your PC" warning the first time you run it.

1. Click **"More info"**.
2. Click **"Run anyway"**.

You only need to do this once per installation.

### macOS (Apple Silicon)

1. Download `ZArchive-macos-arm64-<version>.zip`.
2. Double-click the zip to extract it — you'll get **ZArchive.app**.
3. Move `ZArchive.app` wherever you like (Desktop, Applications, anywhere).
4. Double-click **ZArchive.app** to run it.

#### First launch — macOS Gatekeeper

Because ZArchive is not notarised with Apple, macOS will block it on first open. Pick either method:

**Option A — System Settings (no Terminal needed)**
1. Try to open ZArchive.app — click **Done** on the warning dialog.
2. Open **System Settings → Privacy & Security**.
3. Scroll down — you'll see *"ZArchive was blocked"*.
4. Click **Open Anyway**, enter your password, then open the app again.

**Option B — Terminal (one command)**
```
xattr -dr com.apple.quarantine /path/to/ZArchive.app
```
Then double-click normally — no more dialogs.

You only need to do this once.

> **Intel Mac:** The current release targets Apple Silicon only. Intel support may be added in future.

### Android

1. Download `ZArchive-android-<version>.apk` on your phone.
2. Tap the downloaded file to install. Android will warn that it's from outside the Play Store — tap **Install anyway** (you may need to allow installs from your browser/files app the first time; Android will prompt you through that).
3. Open **ZArchive** from your app drawer.

The app is signed consistently release-to-release, so future updates install cleanly over the previous version — no need to uninstall first.

---

## How to Use

### Searching for cards

1. Type one card name per line in the search box on the left.
2. Press **Alt+Enter** (or click the **Search** button) to start.
3. Results stream in per store as they respond — you don't have to wait for everything to finish.

**Example:**
```
Shadowspear
Lightning Bolt
Thoughtseize
```

### Pasting a decklist

ZArchive understands standard decklist format. Paste directly from MTGO, Moxfield, or any deck builder — a quantity prefix is stripped from the card name and kept as the number of copies you want:

```
4x Lightning Bolt
2 Thoughtseize
1 Shadowspear
[Creatures]       ← section headers are ignored
# comment         ← comment lines are ignored
```

### Reading the results

Results are grouped per card. Each group shows:

| Column | What it means |
|---|---|
| **Name & Set** | The store's listing title (may include edition or condition) |
| **Store** | Which shop stocks it |
| **Status** | In Stock (green) or Out of Stock (dimmed), plus how many copies the store has when it reports a number |
| **Price** | Listed price in ZAR |
| **Use / Exclude** | Two opposite instructions for the order plans: the tick picks this exact version, the 🚫 bans it from ever being picked. See [Steering the plan](#steering-the-plan). |
| **Action** | Opens the listing in your browser |

In Stock and Out of Stock listings are split into separate tables. Click any row to open the product page. Hovering a thumbnail shows a larger card art preview.

### Quantities

If you asked for more than one copy of a card, that card's group header shows the number you want (e.g. **×4**), and any listing whose store reports a stock count shows it next to the listing (e.g. **2 available**). Not every store publishes a count, and for single-copy requests ZArchive deliberately skips the extra stock check — any in-stock listing already covers a one-copy need — so a listing with no count shown simply means "in stock, exact number unknown".

### Card Summary panel

A collapsible **Card Summary** panel above the results shows at a glance which cards were found and which weren't.

### Order Lists tab

Switch to the **Order Lists** tab to see three buying plans (populated once you've run a search):

- **Cheapest total** — picks the cheapest in-stock listing for each card, grouped by store. Best when price is everything, and ignores what the extra parcels cost you.
- **Balanced** — the lowest *all-in* cost: it counts about **R110 delivery per store** on top of card prices, so a cheaper card only wins if it beats the extra parcel it would add. Usually the one you actually want.
- **Fewest packages** — covers your full list from the smallest number of stores. Best when you want to minimise shipping costs.

Every plan's totals row shows the same three figures: the card **total**, the **delivery estimate** (R110 per store in that plan), and the **all-in** figure. Only Balanced actually optimises against delivery — the other two just report it — but showing it on all three is what lets you compare them. Cheapest total often wins on cards and loses on all-in by spreading the order across more shops.

All three buy exactly the same cards — they only disagree about which store each one comes from, so the **Not fully available** list is identical whichever you pick. R110 is a flat estimate, not a quote: real courier fees vary by store, basket size and whether they run free delivery over some threshold.

Each line shows how many copies to buy from that store (**×2**) alongside that listing's stock count where the store reports one, so it's clear why a card was split across shops. Each plan shows the total cost and, at the bottom, a **Not fully available** panel listing anything it couldn't source — each card with the reason next to it:

- **(out of stock)** — stores list the card, but every listing is sold out.
- **(1 store didn't answer)** — that store timed out or rate-limited us, so its stock is genuinely unknown. Re-run the search before treating the card as unavailable.
- **(pinned listing unavailable)** — you picked specific versions for that card ("Use this version" on a results row) and none of them is in stock right now. Tick **Top up pinned shortfalls elsewhere** to let the plan buy the rest from other stores.
- **(2 of 4 found)** — the plan already includes a partial buy; it just couldn't reach the quantity you asked for.
- **(in stock, but no price shown)** — a store has it but doesn't show a price, so it can't go into a plan. In practice this is [Dracoti while you're not signed in](#dracoti-sign-in).
- **(excluded from orders)** — stock exists, but you excluded the store selling it or every remaining version of it. Undo it from the **Not in orders** tray (see below).
- No reason shown — no store returned that card at all.

Click a store name to open its homepage; click a listing row to open the product page. An **Exclude owned** toggle above the tabs drops any card already in your [imported collection](#collection-import) from both plans.

### Steering the plan

Three controls decide *which* listing each card comes from. All of them re-plan live — the totals update the moment you click, with no re-search — so you can flip one on and off to see exactly what it costs you.

- **Pick the versions you want** — the tick in the **Use / Exclude** column of a results row. That card is then sourced only from the versions you ticked. You can tick **one version per copy you asked for**: a `4 Lightning Bolt` line lets you pick four different printings and buys one of each, while a `1 Lightning Bolt` line takes a single pick as before. The card header shows a running **`2 of 4 versions chosen`** badge, and the remaining ticks grey out once you've chosen a version for every copy — untick one to swap. Pick fewer versions than copies and each one still gets at least a copy, with any remainder coming from the cheapest version you picked; if your picks can't cover the full quantity, tick **Top up pinned shortfalls elsewhere** on the Order Lists tab to let the rest come from other stores.
- **Ban a version** — the 🚫 in the same column. Useful across a multi-card search when one or two printings are wrong (wrong art, wrong condition) but you're happy with everything else the stores have: the plan just moves to the next-best listing. Picking and banning the same listing are opposites, so turning one on clears the other.
- **Exclude a store** — the ⊖ icon in a store's header on the Order Lists tab. That store drops out of all three plans, its cards re-source elsewhere and its delivery estimate comes off the total. Its listings stay visible in Search Results — this only affects what the plans buy, not what gets searched. (To stop a store being *searched* at all, untick it in the left panel instead.)

Excluded stores and banned versions collect in a **Not in orders** tray at the top of the Order Lists tab. Click any chip there to put it back, or **Clear all** to reset. They're saved preferences: they survive restarts and new searches until you undo them.

Pins and per-card exclusions work the other way round — they stay with the cards they belong to, so re-running the same list keeps them and searching a different list starts clean.

### Saved Lists & Results

The left panel has a **Lists** / **Results** switcher for keeping track of searches you run often:

- **Lists** — save your current card list under a name (the bookmark icon next to the switcher) so you can reload it later without retyping it.
- **Results** — snapshot the current search results under a name + optional note, so you can come back and compare prices later without re-running the search.

Both support editing, deleting, and (if you have more than a few) an overflow view listing everything you've saved. These are what [Google Drive sync](#sync-across-devices-google-drive) keeps in sync across your devices.

### Import & export (desktop)

The **⋮ menu** next to the Lists/Results switcher can save the current list/results (greyed out if there's nothing to save), export everything you've saved to a `.json` file, or import one back in. Each saved list/result row also has its own small **⋮** with an **Export** option, for exporting just that one item — bulk export-all is there too, but optional.

- **Export** (per row) / **Export all lists** / **Export all results** — writes one saved list or result (or everything of that type) to a JSON file you choose, for backing up or sharing. File dialogs default to your **Documents** folder.
- **Import from file…** — reads a previously-exported JSON file back in, applying whatever it contains (lists, results, or both). Items ZArchive hasn't seen before are added automatically; if an item was already exported from this same install before (so it matches an existing saved list/result), you're asked whether to **merge** (combine the two card lists/results), **replace** (overwrite the existing one), or **copy** (keep both as separate saved items).

This is separate from Google Drive sync above — it's a manual, one-off file you control, rather than automatic background syncing. Android doesn't have this yet.

---

## Sync across devices (Google Drive)

ZArchive can keep your saved card lists and saved search results in sync between all your devices — desktop and Android — using your own Google Drive. No ZArchive account, no ZArchive-run server: everything moves directly between your devices and your Drive.

### Connecting

- **Settings menu → Connect Google Drive**, or the **sync icon** in the header (title bar on desktop, top bar on Android).
- The first time you save a card list, ZArchive also offers a one-time prompt to connect — you can dismiss it and connect later from Settings any time.
- Sign in with the Google account you want to sync through and approve access. ZArchive only ever requests access to a single folder it creates itself (see below) — never your whole Drive.

### What happens after connecting

- ZArchive syncs automatically on launch, and a few seconds after any list or result is saved, renamed, or deleted.
- Click the header sync icon (or **Settings → Sync now**) to sync immediately.
- A slim status bar briefly shows **Syncing…** / **Synced** / an error message at the bottom of the window.

### Where your data lives

ZArchive creates a folder named **ZArchive** in your own Google Drive (visible under "My Drive" — not a hidden app folder) containing a single file, `zarchive-sync.json`, with all your synced lists and results. You can open, inspect, or back it up like any other Drive file.

### If the same list exists on two devices

Each saved list/result gets a unique ID when first created. Two lists only merge if they share that ID (e.g. the same list, edited on both devices) — the newer edit wins. Two *different* lists that happen to share a name (e.g. both called "Draft picks", created independently on each device) are never merged into one; the newly-synced copy is named **"Draft picks (Cloud)"** so nothing is silently overwritten.

### Disconnecting

**Settings → Disconnect Google Drive** stops syncing and clears ZArchive's local record of the connection. Your data stays in the ZArchive folder in your Drive — delete it yourself from Drive if you want it gone entirely. To fully revoke ZArchive's access to your Google account, visit [myaccount.google.com/permissions](https://myaccount.google.com/permissions).

---

## Search Monitors

The **Search Monitors** tab (next to Search Results and Order Lists) watches a card list for you in the background and alerts you when something turns up — no need to keep the app open or re-run searches yourself.

1. Open the **Search Monitors** tab and paste the card(s) you want watched (one per line, same format as the main search).
2. Set **Check every** to how often it should run (in hours, minimum 1).
3. Optionally narrow **Stores to monitor** — everything is selected by default.
4. Flip the switch **On**.

When a check finds a new listing, you're notified immediately:
- **Desktop:** a popup lists what was found, with a link straight to each listing.
- **Android:** a system notification appears for each hit.

Every past check is kept in a **history trail** (visible from the tab) so you can see when it last ran and what it found, even if nothing new turned up.

> **Android battery notice:** Android aggressively kills background apps, so the monitor runs as a low-priority foreground service (a permanent, silent notification while it's on — this is what keeps it alive) rather than relying only on Android's own scheduler. The system still enforces a daily runtime cap on this kind of background service; if it's ever hit, ZArchive stops the monitor cleanly rather than crashing, and it resumes on the next scheduled check or app launch. After you restart your phone, scheduled checks carry on by themselves; the permanent notification comes back the next time you open ZArchive.

---

## Collection Import

If you track your real Magic collection in **ManaBox**, ZArchive can cross-reference it against your searches so you don't accidentally re-buy cards you already own.

1. **Settings → Collection Import**.
2. Export your collection from ManaBox as a CSV.
3. Click **Import from file…** and pick the CSV (or **Import from Google Drive** on another device, once you've imported from a file at least once — this also uploads the file to your synced ZArchive Drive folder).
4. Choose which binders/lists count as "owned" — everything is included by default. ManaBox lists (Wishlist, etc.) are usually reference-only and worth excluding; binders are usually the real collection.

Once imported, cards you already own get a green **✓ In your collection** badge in search results and order lists, and an **Exclude owned** toggle on the Order Lists tab lets you drop them from both buying plans entirely.

---

## Settings

Settings are available in the left panel and the gear menu in the title bar. All settings persist between sessions.

### Left panel toggles

| Setting | Default | What it does |
|---|---|---|
| **Ignore basic lands** | On | Strips Plains, Island, Swamp, Mountain, Forest (and snow variants) from your search list. |
| **Include The Warren** | Off | Includes The Warren in searches. It's slower than other stores because it uses a headless browser to bypass JS protection — expect a few extra seconds per search. |
| **Auto-open Luckshack** | Off | Opens each card's Luckshack search in your browser when a search starts. Luckshack is Cloudflare-protected and can't be searched directly — this is the next best thing. |

### Gear menu (title bar)

| Setting | What it does |
|---|---|
| **Early Access** | Opt in to pre-release builds. These may have new features or experimental fixes not yet in a stable release. |
| **Check for updates** | Manually trigger an update check. Shows the current version. |
| **Connect Google Drive** / **Sync now** / **Disconnect Google Drive** | Manage cross-device sync — see [Sync across devices](#sync-across-devices-google-drive) above. |
| **Sign in to Dracoti** / **Sign out of Dracoti** | Needed to see Dracoti's prices — see [Dracoti sign-in](#dracoti-sign-in) below. |
| **Collection Import** | Import your ManaBox collection — see [Collection Import](#collection-import) above. |
| **Report a bug** | Opens a GitHub issue in your browser with the `bug` label pre-applied. |
| **Support ZArchive** | Opens the Ko-fi support page. |

### Dracoti sign-in

Dracoti only shows prices to signed-in customers. Until you sign in, its listings still appear in your results, but with **N/A** as the price, and they're left out of the Order Lists. A warning at the top of that tab says so.

When you search with Dracoti active and aren't signed in, ZArchive asks what to do (hover, or tap on Android, the **?** next to each button for details):

- **Sign in** — opens Dracoti's own login page. ZArchive picks up your session once you're in and runs the search. On desktop this needs Chrome or Edge; on Android it opens inside the app. No account yet? **Create one** takes you to Dracoti's sign-up page.
- **Not now** — searches without Dracoti's prices and asks again next time.
- **Remove Dracoti** — turns Dracoti off for this and all later searches. Turn it back on under **Search Options → Stores**.
- **Don't show again** — searches without Dracoti's prices and stops asking.

ZArchive never sees your password. It keeps only the sign-in session, on that device, and sends it only to Dracoti. Sessions expire, and ZArchive asks you to sign in again when yours does; ticking **Remember me** on Dracoti's page makes it last longer. You can sign in or out any time from the gear menu.

ZArchive doesn't check how many copies Dracoti has, because that check works by adding cards to a cart, and once you're signed in that would be your real one. Plans therefore count each Dracoti listing as one copy.

### Luckshack links

Even with Auto-open Luckshack off, every card in the results has a **Luckshack** chip you can click to open that card's search in your browser.

---

## Automatic Updates

ZArchive checks for updates every time it launches. A slim status bar appears at the bottom of the window while checking, and briefly shows the result.

If a newer version is available, a dialog appears. Click **Download & Install** — ZArchive will download the update in the background (progress shown), then close itself, replace its own files, and relaunch automatically. No manual zip extraction needed.

To opt in to pre-release (Early Access) builds, enable **Early Access** in the gear menu. Pre-release builds may have new features not yet in a stable release.

On Android, the update flow is the same up through the download; ZArchive then hands the downloaded APK to Android's own package installer, which asks you to tap **Install** to finish (a system requirement — apps outside the Play Store can't silently replace themselves).

---

## Where ZArchive stores data

ZArchive never writes into its own installation folder at runtime.

### Windows

| What | Where |
|---|---|
| Card image cache | `C:\Users\<you>\.zarchive\images\` |
| Settings & saved lists/results | `C:\Users\<you>\.zarchive\zarchive.mv.db` (local embedded database) |

### macOS

| What | Where |
|---|---|
| Card image cache | `~/.zarchive/images/` |
| Settings & saved lists/results | `~/.zarchive/zarchive.mv.db` (local embedded database) |

> Older versions stored settings in the Windows registry (`HKCU\Software\JavaSoft\Prefs\zarchive`) or a macOS `.plist`. ZArchive migrates those into the database above automatically, once, the first time you launch a version that supports it — nothing to do on your end.

### Android

Everything (image cache, settings, saved lists/results) lives in the app's own private storage, managed automatically by Android — there's nothing to browse or clean up manually.

The image cache can be safely deleted at any time (Windows/macOS) — ZArchive will re-download art on next search.

---

## Uninstalling

### Windows

1. Delete the `ZArchive` folder.
2. Delete `C:\Users\<you>\.zarchive\` — this removes the image cache, settings, and saved lists/results (optional; skip it to keep your data around in case you reinstall later).

### macOS

1. Delete `ZArchive.app`.
2. Delete `~/.zarchive/` — this removes the image cache, settings, and saved lists/results (optional; skip it to keep your data around in case you reinstall later).

### Android

Uninstall it like any other app (long-press the icon → **Uninstall**, or **Settings → Apps → ZArchive → Uninstall**). This removes all of ZArchive's local data automatically.

If you connected Google Drive sync, uninstalling does **not** revoke that access on its own — visit [myaccount.google.com/permissions](https://myaccount.google.com/permissions) to remove it if you want to.

---

## Troubleshooting

**"Windows protected your PC" / can't open the app**
Follow the SmartScreen steps above (More info → Run anyway). You only need to do this once.

**macOS says the app can't be opened / "Done" or "Move to Bin" dialog**
Go to **System Settings → Privacy & Security**, scroll down, and click **Open Anyway** next to ZArchive. Alternatively, run this in Terminal:
```
xattr -dr com.apple.quarantine /path/to/ZArchive.app
```
Then double-click normally.

**"A store always shows no results"**
Some stores use Cloudflare protection or rate-limiting. Try searching again later. If a store consistently returns nothing, it may be temporarily blocking automated requests.

**"Why is a big search so slow?"**
Searches with a lot of cards, a lot of stores, or requested quantities above 1 (which trigger a live stock check on some stores) are automatically paced more conservatively to avoid getting rate-limited — the app shows an explainer before a search like this starts, since it can take several minutes to tens of minutes for the largest searches. This is deliberate: going slower is what keeps a search from getting blocked partway through on stores that are sensitive to request volume. It can't guarantee zero rate-limiting on every store, but it meaningfully reduces it.

**"Card art is not loading"**
Art is fetched from Scryfall and cached locally. Check your internet connection. If art was loading before but stopped, delete `~/.zarchive/images/` and search again.

**"The Order Lists tab is empty"**
It populates once you've run at least one search — there's nothing to build a buying plan from before that.

**"A card I can see in the search results isn't in the buying plan"**
Check the **Not fully available** panel at the bottom of the Order Lists tab — it now says why next to each card. The three that surprise people: **(N stores didn't answer)** means a store was rate-limited or timed out for that card, so re-running the search usually fixes it; **(pinned listing unavailable)** means a listing you pinned for that card is out of stock, and the plan won't substitute another one unless **Top up pinned shortfalls elsewhere** is ticked; **(excluded from orders)** means you excluded the store or the version yourself — the **Not in orders** tray at the top of the tab lists everything you've excluded, and one click puts any of it back.

**"A whole store vanished from my buying plan"**
Look at the **Not in orders** tray at the top of the Order Lists tab. Excluding a store is remembered across restarts and new searches, so one from a previous session may still be in effect. Click its chip to put it back.

**"Prices look wrong"**
ZArchive pulls prices directly from each store at search time. If a price looks off, click the row to open the store's own product page and verify.

**"The Warren is missing from results"**
The Warren is excluded by default because it uses a headless browser and is noticeably slower. Enable **Include The Warren** in the left panel to include it.

**"Google Drive sync says failed / won't connect"**
Check your internet connection and try **Settings → Sync now** again. If it keeps failing, disconnect and reconnect from Settings — this re-runs the Google sign-in from scratch, which clears up most issues (e.g. a revoked or expired permission).

**"Search Monitors stopped checking on Android"**
Android limits how long a background service can run per day; if your monitor's been on for a long stretch it may pause until the next scheduled check or the next time you open the app. Making sure ZArchive's battery setting is "Unrestricted" (Android Settings → Apps → ZArchive → Battery) helps it survive longer between checks. Opening ZArchive once after restarting your phone also helps, because that brings back the permanent notification that keeps the monitor alive.

---

## Supporting ZArchive

ZArchive is free and always will be. If it saves you time or money hunting singles, a Ko-fi is always appreciated — it helps cover ongoing development time.

[![Support on Ko-fi](https://img.shields.io/badge/Support%20on%20Ko--fi-%23FF5E5B?style=flat-square&logo=ko-fi&logoColor=white)](https://ko-fi.com/icaruscomplexza)

No pressure at all — enjoy the app either way.

---

## About

ZArchive is free, open-source software released under the [MIT License](LICENSE).

Built with [Kotlin Multiplatform](https://kotlinlang.org/docs/multiplatform.html) + [Compose Multiplatform](https://www.jetbrains.com/lp/compose-multiplatform/) (desktop + Android from one shared codebase). Card art via [Scryfall](https://scryfall.com/).

Contributions and bug reports welcome on the [Issues page](https://github.com/IcarusComplex/zarchive/issues).
