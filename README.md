# BZ Flips (Fabric, Minecraft 26.2)

Shows the best bazaar flips from Hypixel's live API, with on-screen buttons to open them.
**Not yet compiled or tested in game.** All mods are used at your own risk on Hypixel.

## Get the .jar
Option A, on your PC: install Java 25, open a terminal in this folder and run
`gradlew.bat build` (Windows) or `sh gradlew build` (Mac/Linux).
The mod is `build/libs/bzflips-1.0.0.jar`.

Option B, no installs: upload this folder (including `.github`) to a GitHub repo,
open the Actions tab, run "build" and download `bzflips-jar`.

## Install
Install Fabric Loader for 26.2, then put the jar and Fabric API in your `mods` folder.

## Buttons
Open your inventory or the Bazaar. The buttons are on the left.
| Button | Action |
|---|---|
| Show/Hide flips | Turns the list on or off |
| Refresh | Loads the newest prices into the list |
| Item name | Opens it in the Bazaar (`/bz`, needs a Booster Cookie). Hover for prices |
| B / S | Copy the buy order / sell offer price |

## Flipping
Click the item, choose Create Buy Order, and paste the price into the sign.
When it fills, create a sell offer. Check the in-game prices first.

## Glacite Mineshaft corpses
Corpses get a coloured box, name and distance, visible through walls, and a chat summary.
Only corpses the game has loaded can be found, so far ones appear as you get closer.
Official Hypixel does not allow ESP: set `corpseEsp` to false before playing there.

## Settings
`config/bzflips.json`: tax, max price per item, minimum volume, max margin, rows, corpseEsp,
budget, marketSharePercent.

Flips are ranked by estimated coins per hour: profit per item times the items you can
realistically move, limited by trade volume, your budget and one order. It is an estimate.
