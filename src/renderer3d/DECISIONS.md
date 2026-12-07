### Steps

STEP                                ORACLE
1 3d Graphics                       eyes                  TWIST
2 Player movement                   eyes
3 Collision                         test/run
4 Interactable objects              test/run
5 Monster movement and animation    test/run/eyes
6 Add many monsters and behaviors   test/run
7 Procedural map generation         test/run/eyes         TWIST
8 Levels and survive time           test/run
9 Home page and start buttons       test/run/eyes
10 Death, restarts, pause           test/run/eyes

### Extra feature

I want this to be procedural generation of a map, such that you can walk forever, and get lost. Also getting a new map every time. I believe this is good size because it requires good data handling to be able to wander forever, and it is a cool concept in general.

### Entry 1 — <step 3d graphics>
Prompt(s):   Asked to create a graphics engine which has a superclass object, and implimenting subclasses that represent different objects in the scene. 
Result:      I accepted, but noticed while I watched it code, that each file had "show object" code not in itself, but in the main scene class, which is not scalable for many object types. I reran and told it to pass graphics 2d to each  object such that it could render itself correctly. Verified by: I ran the TestWorld.java, and looked at the scene to understand how it was rendering.
Went wrong:  It structured it in a way that wasn't entirely scalable (show object in a scene class not in each object), so I recommended a fix and it performed such.

### Entry 2 — <step better rendering>
Prompt(s):   Initially graphics was done with lines to represent where the objects would be, which were not filled in. To fill them and add definition I asked to create a grid lighting system, such that rendering could still be done quickly while making it look better.
Result:      I accepted, it did very well on lighting, and filled in the graphics with color.
Went wrong:  It was very slow, so I asked it to "bake" the lighting in, like Unity does, so it could run faster. Also I asked for movement to be done with delta time, so it would be less noticeable if framerate drops.

### Entry 3 — <step complex objects>
Prompt(s):   Right now it is only simple objects like boxes and spheres, but I want groups of objects to make complex things like houses. I asked it to make a new object called group, which takes in many objects and groups them as a prefab.
Result:      I accepted, it did well on combined objects, putting them in a local frame of coordinates and it still works with the global world.
Went wrong:  For this step nothing did.

### Entry 4 — <step better colliders>
Prompt(s):   Currently collisions are done for a point, but that leads to the camera going into an object, so I recommended giving the player an ellipsoid hitbox. I also recommended giving this collider capability to a superclass Character, so that enemies could eventually inherit this type of collider.
Result:      I accepted, it worked well and now the player no longer went inside of buildings.
Went wrong:  It did have an error where the player would teleport when colliding at certain angles, I reported the issue and it was fixed.

### Entry 5 — <step generated maps>
Prompt(s):   I wanted the world to be procedurally generated from a random seed at the start of every game: mostly maze pathways with dead-ends, occasional open areas, and randomly generated features (neighborhoods, long sewers, empty pools/plazas). A given seed must recreate the exact same world, and to keep memory low only the chunks near the player should exist, generating as the player moves and deleting behind them.
Result:      I accepted. Added WorldGenerator (deterministic seeded isSolid() over an infinite cell grid: per-chunk maze via a seeded recursive backtracker, plus plaza/pillars/sewer/neighborhood features, and a forced central cross on every chunk so adjacent chunks always connect), and ProceduralWorld (streams chunks in a small radius around the player, builds each as a Group of wall boxes, and drops far chunks). TestWorld now rolls a fresh random seed each launch (or takes one as an argument to reproduce). The floor and ceiling are static giant boxes and lighting is a single high-ambient + distant overhead light, because geometry is baked once against static lights - moving the floor or adding per-chunk lights would force the whole world to re-bake every time a chunk streamed in.
Went wrong:  My first findSpawn had an inverted test and returned a wall cell (the player would spawn inside a wall); I caught it with a headless determinism/connectivity/spawn checker, fixed the condition, and re-verified that the same seed is deterministic, every chunk edge has a door, and a flood fill reaches 200k+ open cells from spawn across several seeds.

### Entry 6 — <step maze polish: no long halls, findable features, lights, World superclass>
Prompt(s):   Too many long hallways (could see all the way down); couldn't find neighborhoods/sewers; add lights around occasionally; make a superclass World so there's a handcrafted test world plus the procedural game world.
Result:      Introduced a World interface (update/render/colliders/syncLights/describe) with two impls: GameWorld (the renamed procedural streaming maze) and StaticWorld (a handcrafted arena of boxes/spheres/pyramids/columns, prefab houses, light poles and sidewalks for renderer/collision regression testing). The renderer now depends only on World and calls world.syncLights(ctx) each frame (cheap no-op unless the light set changed).
             Fixed the long hallways at the root: the old forced full-width central cross used the same local index in every chunk, so those rows/columns lined up into infinite straight corridors. Replaced it with four single-cell point-doors at the edge midpoints (each touches an always-open odd/odd maze room, so cross-chunk connectivity still holds) and added a braid pass that knocks out extra walls at most dead-ends, turning long culs-de-sac into short twisty loops. Sewers keep their straight tunnels but only via randomized cut lines that do not align across chunks.
             Made features discoverable/distinct: plazas/pillars get a bright lamp post, neighborhoods now place a compact house (Box + short Pyramid roof) in an open interior cell, and the HUD shows the current chunk's feature name. Added sparse streaming lamps: ~34% of chunks carry a deterministic warm point light near their center; syncLights rebuilds the light set only when the nearby-lamp signature changes (crossing into/out of lit areas), so baked faces are invalidated only occasionally, not every frame.
Went wrong:  My first no-long-hall checker flagged maxRun up to ~65 cells even after the fix, but it was counting the intentionally-open plazas/pillar halls/sewer tunnels. I refined the metric to measure corridor runs only (open cell with solid walls on both sides) and it dropped to <=9 cells; all seeds pass determinism, open-spawn, door-connectivity, ~99% reachable flood-fill, lamp density, and 5-feature variety.

### Entry 7 — <step lit floor + big rare features>
Prompt(s):   Make the floor also be lit (it was staying dark/flat). The small props (light poles, single houses) were fine but I wanted rare-but-big things that look oddly real here: whole neighborhoods with sidewalks and a road, parks with trees, etc.
Result:      The floor was dark because it was one giant Box whose single baked centroid sits at the origin - streaming lamps far from origin never reached that face, so it only ever showed flat ambient. I replaced the giant floor with a per-chunk subdivided floor Plane tile (one cell per maze cell, added inside each chunk Group in GameWorld.buildChunk) so each floor cell near a lamp bakes its own shading; light now pools on the ground around every lamp. The ceiling stays one large static box (it's above the lamps and reads fine dark). I also bumped lamp range/intensity slightly so the ground pools are visible.
             Added real-life big features. Neighborhoods (WorldGenerator.applyNeighborhood) are now a maze base with a horizontal + vertical asphalt "street" opened on randomized per-chunk lines (so roads rarely align into a long hall) widened at the crossing; GameWorld.addNeighborhood lays dark road decals with dashed yellow center lines, grey sidewalks beside the streets, up to three compact houses (Box + short Pyramid roof + door/window, all sized under the 3.0m ceiling), and two short streetlamps at the crossing. Added a new PARK feature: a fully-open green interior with a solid hedge ring; GameWorld.addPark scatters simple trees (brown trunk Box that collides + green Sphere canopy clamped under the ceiling) via a deterministic per-chunk RNG, a stone-rimmed blue pond, and a couple of park benches. Exposed WorldGenerator.chunkRandom() and neighborhoodStreets() so the prop layout is deterministic and matches the cleared walls exactly.
Went wrong:  First prop pass used Prefabs.house/lightPole, but those are ~4.3m/6m tall and poke through the 3.0m maze ceiling, so I wrote compact in-world versions sized to fit. My Sphere tree call used the Ellipsoid 7-arg constructor; the Sphere ctor is (x,y,z,radius,color), fixed. The temp bake harness (headless getPolys pass) caught this class of issue - it exercised every feature's prop builder across a 7x7 window of chunk centers for 5 seeds with no exceptions, ~880k-990k faces baked, all 6 features present, corridors still <=9 cells.