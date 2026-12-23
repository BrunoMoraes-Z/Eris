# Eris test pack

The modpack every system and performance test with real mods runs on: 76 mods (Minecraft 1.21.1,
NeoForge 21.1.268), a subset of the ATM10 8.8 server files with the required dependencies. It covers
biomes and dimensions (Oh The Biomes We've Gone, Regions Unexplored, Twilight Forest, Undergarden),
entities (L_Ender's Cataclysm, Creeper Overhaul, Deeper and Darker), machines (Create, Mekanism,
Immersive Engineering, Ender IO, AE2, Refined Storage), fake players and automation (Modular Routers,
CC: Tweaked, Advanced Peripherals, Just Dire Things, Building Gadgets 2), the HUD (Jade,
JourneyMap, AppleSkin, JEI) and permissions (FTB Ranks, Essentials and Chunks). The full ATM10 is
left for a much later stage.

`mods.txt` lists the SHA-256 and file name of every jar. No jar is in the repository.

## Building it

From a directory with the extracted ATM10 8.8 server files (`mods/` and the NeoForge installer):

```
./gradlew :testkit:testPack -Deris.testpack.source=<ATM10 server files>
```

This writes `local/testpack/`:

- `official/` and `eris/`: the two server directories of the tests (`-Deris.test.pack=<repo>/local/testpack`).
- `eris-testpack-client.zip`: the same mods for a client.

## Playing on it

1. Create a NeoForge 21.1.268 instance for Minecraft 1.21.1 in your launcher.
2. Extract `eris-testpack-client.zip` into the instance folder and give it at least 4 GB of memory.
3. On the server, put the Eris jar next to the `mods/` folder of a copy of `eris/`, accept the EULA
   and start it with Java 21.

The pack ships no ATM10 configs or KubeJS scripts, so recipes and world generation are the mods'
defaults.
