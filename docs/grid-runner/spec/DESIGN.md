# Grid Runner: Overdrive: design

Grid Runner: Overdrive is a top-down highway runner. Your car races up a four-lane neon highway on its own; you change lanes, route the reactor's power between Thrust, Shield and Jammer, and ride through gates that change the scenery and, every third gate, the car. It came to Sable Games as a stand-alone Android app (a `SurfaceView` game with its own menus) and was ported into the `:games` module for 2.2.0. This page describes the port as it is in this repository.

## Where the code is

Everything is in `games/src/main/java/org/sableos/games`, with the `Gr` prefix:

| File | What it holds |
| --- | --- |
| `GridRunnerModels.kt` | The data types (reactor, vehicles, stages, gates, paints), the run's moving parts (cars, cruisers, drones, sparks, popups), the phases, the feedback events and `GrProgress` (wallet, best distance, paint) |
| `GridRunnerData.kt` | Generated from `docs/grid-runner/data/grid_runner_config.json` by `tools/gridrunner/gen_data.py`. Do not edit by hand: change the JSON and run the script |
| `GridRunnerRun.kt` | `GrRun`: one run, as plain Kotlin with no Android in it. Seeded, stepped by the frame loop and unit tested in `GridRunnerRunTest` |
| `GridRunnerRender.kt` | `GrRenderer`: the road, cars, gates, top HUD, banner, reactor deck, crash panel and garage, drawn on the native canvas |
| `GridRunnerScenery.kt` | `GrSceneryPainter`: the twelve roadside sceneries and the Industrial Viaduct |
| `GridRunnerFeedback.kt` | `GrFeedback`: vibration patterns for lane changes, near misses, gates, the Jammer, Shield hits and crashes |
| `GridRunnerScreen.kt` | `GridRunnerScreen()`: keys, taps, the frame loop and saving progress |

The car, traffic, cruiser and drone pictures are vector drawables in `games/src/main/res/drawable/gr_*.xml`. The app's icon is in `games/src/gridrunner/res`, and `games/src/gridrunner/AndroidManifest.xml` adds the `VIBRATE` permission.

## Shell and screens

The game runs inside `GameShell`, like every Sable game, so the shell's title menu, How to play, Controls (rebindable keys) and pause menu replace the uploaded game's own menus. The shell's one option is Vibration (On or Off). Inside the board there are three screens:

1. **Garage.** The road scrolls behind a showcase of the Viper-01. Left and right (or a tap on a swatch) pick one of five paints: Cyber Cyan, Crimson Pulse, Solar Gold, Rose Magenta and Stealth Carbon. Enter, Space or the Launch button starts a run.
2. **Riding.** The run itself.
3. **Crashed.** A panel with the distance, the credits of the run, the wallet and the best distance. Enter or Space (or a tap) rides again; N goes back to the garage.

A menu on top pauses the frame loop and lets go of the throttle. A frame is capped at 50 ms, so a long pause never throws the car through the traffic.

## Controls

| Key | Does |
| --- | --- |
| A or Q, D or E, trackpad left and right | Move one lane (held inside the four) |
| W, S, trackpad up and down | Surge and brake while held |
| J, or 1 | Thrust |
| K, or 2 | Shield |
| L, or 3 | Jammer |
| Enter, Space | Launch, ride again |
| P | Pause |
| N | Back to the garage |

On the Titan 2 the shell normally turns I J K L into moves; Grid Runner opts out (as Words and Tartarus Breach do), so J K L stay the reactor keys there. Every key in the table except the trackpad can be changed in Controls. By touch, a tap on the left or right half of the road steers, the three buttons on the bottom deck pick Thrust, Shield and Jammer, and a tap after a crash rides again.

## The reactor

| Value | Default |
| --- | --- |
| Energy | 100 |
| Refill | 11 a second, whenever you are not thrusting |
| Thrust drain | 9 a second (times the car's drain multiplier); the reactor drops back to Shield when empty |
| Thrust speed | 1.32 times the stage's speed |
| Shield hit | 30 energy (times the car's Shield multiplier) |
| Jammer pulse | 20 energy |

The Jammer leaves the reactor on Jammer, with no Shield, until J or K is pressed, as in the original game.

## Credits

| Event | Credits |
| --- | --- |
| Near miss (passing next to a car) | 150, times the car's Thrust multiplier while thrusting, doubled for 12 seconds by a credits gate |
| Shield hit on traffic | 0 (and the car is removed) |
| Shield-ram a drone | 300 (the Aegis-X also gets 15 energy back) |
| Shield-ram a cruiser (Takedown) | 350 |
| Dodge a cruiser's lunge (Evaded) | 100 |
| Thrust until a cruiser drops off the screen (Outrun) | 150 |
| Jam a cruiser / a drone (Escaped) | 250 / 200 each |
| Hit the lit lane of a bonus gate | The gate's credits (400 to 800) |
| Stage swap gate | 250, 500 or 750 |

Credits of a run are banked in the wallet when it ends, and the best distance is kept. Both are in the app's preferences (`sable_gridrunner`), with the chosen paint.

## Stages, gates and cars

Each stage has three gates; the third swaps to the next stage and car and refills the reactor. Gates span the road. A **split gate** gives the left two lanes one prize and the right two another; a **bonus gate** lights one lane at random.

| Stage | From | Car | Perk | Gates (the scenery each one leads into) |
| --- | --- | --- | --- | --- |
| 1 Neon Suburbs | 0 km | Viper-01 Courier | Snap-weave agility | 1.7 km split, energy or double credits (Synth Villas); 3.4 km bonus, 400 (Outer Hood); 5.1 km swap (Cargo Docks) |
| 2 Industrial Viaduct | 5.1 km | Aegis-X Bruiser | Half-cost Shield, energy back on a drone ram | 7.2 km split, full Shield or double credits (Plasma Foundry); 9.3 km bonus, 500 and a stun (Mag-Lev Yards); 11.4 km swap (Financial Plaza) |
| 3 Corporate Core | 11.4 km | Spectre-9 Phantom | The Jammer makes it a ghost for 0.65 s, and costs less | 14.0 km split, energy or an EMP that clears the pursuers (Holo-District); 16.6 km bonus, 600 (Citadel Approach); 19.2 km swap (Orbital Skyway) |
| 4 Overdrive Grid | 19.2 km | Hyperion-V Apex | Near misses pay 3 times while thrusting | Endless: a gate every 3.1 km from 22.3 km, alternating a split (energy or double credits) and an 800-credit bonus, through Orbital Skyway, Data Tunnel and Hyper-Core; the speed rises 8 km/h for every km |

Each stage sets its own speed (145 to 275 km/h), traffic rate, wave size and how often cruisers and drones come. Cruisers start at 1.7 km and drones at 7.2 km.

## Traffic and pursuers

- **Sedans** keep their lane. **Trucks** are slow and long. **Vans** blink, then change lane.
- **Police cruisers** come up from behind, tailgate in your lane, flash INTERCEPT and lunge (a PIT). Step aside, Shield-ram, jam or outrun them.
- **Drones** lock onto your lane and lunge from behind. Shield-ram or jam them.
- A hit that the Shield can't take ends the run.

## Tuning

Everything that is balance lives in `docs/grid-runner/data/grid_runner_config.json`: the reactor, the four cars, the four stages and their gates, the endless sector (`endless`) and the paints (`paintTrims`). After changing it, run:

```
python3 tools/gridrunner/gen_data.py
./gradlew :games:testSudokuDebugUnitTest --tests '*GridRunner*'
```

The bounties and timings that the original game kept in code (near miss, takedown, cruiser and drone start distances) are constants at the bottom of `GridRunnerRun.kt`.

## Changes from the uploaded game

- The menus are the shell's. The garage keeps the paint choice.
- The police loop ran twice each frame by mistake, so cruisers moved and timed out twice as fast as their numbers said. It now runs once; their pace needs a playtest.
- The endless right-hand gate said 3X CREDITS but the code doubled them; it now says 2X CREDITS.
- The endless sector's gate spacing, speed-up and prizes moved from code into the JSON.
- Tap steering and touch buttons for the deck, which the documentation described and the code did not have, were added.
- Vibration no longer uses the alarm channel, and it is skipped if the permission is missing.
- Sizes scale with the board, so the same frame fits the Q25's 720 x 720 and the Titan 2's 1440 x 1440, and numbers are formatted the same in every language.
- The app needs Android 11, like every Sable game (the original targeted Android 8).
