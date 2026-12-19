# XNet

Advanced item, fluid, energy, and logic networks.

The `26.2_neo` branch targets Minecraft 26.2, NeoForge 26.2.0.75, and Java 25. It is based on `26.1.2_neo`.

Place `ModXNet/` inside the workspace alongside `McJtyLib/`. Run these commands from the workspace root.

```sh
./gradlew :ModXNet:build
./gradlew :ModXNet:runClientData
./gradlew :workspace:runClient
./gradlew :workspace:runServer
```

The workspace discovers nested checkouts automatically and resolves McJtyLib, RFToolsBase, and The One Probe from their local source projects. The workspace runtime includes all available mods.

The build applies the root workspace's `gradletools.gradle`, then a local copy or sibling `../Multi_neo/gradletools.gradle`, then the remote [MultiWorkspace 26.2 script](https://raw.githubusercontent.com/McJtyMods/MultiWorkspace/26.2_neo/gradletools.gradle). Shared settings select Minecraft, NeoForge, JEI, and library versions; this mod does not override NeoForge.

Standalone builds use `./gradlew build` with Java 25 and resolve McJtyLib and The One Probe from Maven. Standalone builds also need a published compatible RFToolsBase artifact, supplied with `-Prftoolsbase_version=<version>`. Use the workspace for development against unpublished local dependencies.

Validation: all three mod builds, seven mod JUnit regression tests, six McJtyLib regression checks, workspace compilation, all three data generators, and integrated GameTest server startup/ticking/shutdown passed against the local 26.2 sources. The client loaded the mods and texture atlases. The integrated server also emitted unrelated InControl loot-modifier and areas.json errors. Interactive gameplay still needs testing.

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
