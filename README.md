# XNet

Advanced item, fluid, energy, and logic networks.

The `26.1.2_neo` branch targets Minecraft 26.1.2 with NeoForge 26.1.2.99 and Java 25. It was ported from `1.21_neo` (Minecraft 1.21.1).

Build standalone with `./gradlew build`, or place this checkout inside the workspace root and run `./gradlew :ModXNet:build` from the workspace. Standalone RFToolsPower and XNet builds use the published RFToolsBase Maven artifact `26.1.2-7.0.0-1`, with minimum runtime mod version `26.1.2-7.0.0`.

Workspace builds use available McJtyLib and RFToolsBase source projects. The build uses the workspace's `gradletools.gradle` when included there, and otherwise applies the published [MultiWorkspace 26.1.2 script](https://raw.githubusercontent.com/McJtyMods/MultiWorkspace/26.1.2_neo/gradletools.gradle). NeoForge .99 overrides the script's .94 default because the configured JEI runtime requires it.

Standalone builds resolve the published McJtyLib Maven artifact `com.github.mcjty:mcjtylib:26.1.2-10.0.0.1`. The minimum runtime mod dependency remains `26.1.2-10.0.0`. The One Probe uses the 26.1.2 release configured by the shared script.

For integrated development, use `:workspace:runClient` or `:workspace:runServer` from the workspace root. Generate resources with `:ModXNet:runClientData`.

Validation completed with the published McJtyLib artifact: all three workspace builds, seven JUnit regression tests, each mod's data generation, integrated GameTest server startup/ticking/shutdown, and client startup with model/texture loading. RFToolsBase also passed a standalone build using the remote shared script. XNet and RFToolsPower subsequently passed standalone builds using the published RFToolsBase artifact, and the integrated server check passed with both foundation mods loaded from Maven. Full interactive gameplay remains to be tested.

## In-game test setup

Run `/xnet testsetup` in-game as an operator with command permission level 2 or higher.
The setup uses the block at your feet as its origin.
Use `/xnet testsetup <x> <y> <z>` to choose another origin or run from the server console.
The command requires RFTools Power and RFTools Utility.
Use a loaded, clear area. The command checks a 22 × 4 × 5 volume from
`(x - 1, y, z)` through `(x + 20, y + 3, z + 4)`.

- The blue network sorts iron and copper ores and raw metals into two furnaces and feeds coal or charcoal through the sides.
- The two routers publish matching item and energy channels over a pair of powered wireless routers. Each setup uses its own channel names.
- The green network sends oak logs to a powered Tier 1 Crafter and collects the planks, furnace products and other goods in the output chest. Its input power cell displays energy received through XNet.

The command reports the input chest, output chest and receiving cell coordinates.
With the area ticking and default settings, the output chest should contain four iron ingots, four copper ingots, sixteen oak planks and three diamonds after about 45 seconds. Refill the input chest to repeat the test.
