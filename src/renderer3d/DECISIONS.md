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
Prompt(s):   Currently collisions are done for a point, but that leads to the camera going into an object, so I recommended giving the player an ellipsoid hitbox. I also recommended giving this collider capability to a superclass Character, so that enemies could eventually inherit this type of collider.
Result:      I accepted, it worked well and now the player no longer went inside of buildings.
Went wrong:  It did have an error where the player would teleport when colliding at certain angles, I reported the issue and it was fixed.