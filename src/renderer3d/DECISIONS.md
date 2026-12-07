### Entry 1 — <step 3d graphics>
Prompt(s):   Asked to create a graphics engine which has a superclass object, and implimenting subclasses that represent different objects in the scene. 
Result:      I accepted, but noticed while I watched it code, that each file had "show object" code not in itself, but in the main scene class, which is not scalable for many object types. I reran and told it to pass graphics 2d to each  object such that it could render itself correctly. Verified by: I ran the TestWorld.java, and looked at the scene to understand how it was rendering.
Went wrong:  It structured it in a way that wasn't entirely scalable (show object in a scene class not in each object), so I recommended a fix and it performed such.

### Entry 2 — <step 3d lighting>
Prompt(s):   Initially graphics was done with lines to represent where the objects would be, which were not filled in. To fill them and add definition I asked to create a grid lighting system, such that rendering could still be done quickly while making it look better.
Result:      I accepted, it did very well on lighting, and filled in the graphics with color.
Went wrong:  It was very slow, so I asked it to "bake" the lighting in, like Unity does, so it could run faster. Also I asked for movement to be done with delta time, so it would be less noticeable if framerate drops.
