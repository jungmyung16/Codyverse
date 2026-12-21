# Tidehaven · A fishing village and working port

72 original graphics for a 32 px grid. The 16 animations are included in that total. Each graphic is supplied once, either as a standalone PNG or as an eight-frame strip. Building facades face the player. Boats are broadside views for waterways. This is a scenery collection, with no character sprites or directional sailing animations.

| Folder | Graphics | Animation |
|---|---:|---|
| village | 10 | Front-facing buildings |
| beacons | 4 | Moving lanterns at 6 fps |
| fleet | 10 | Eight pennants at 8 fps, two static boats |
| quayside | 14 | Piers, crane, equipment and market stall |
| fishing | 14 | Tools and trade goods |
| shore | 12 | Four floating markers at 6 fps, eight static objects |
| terrain | 8 | 32 × 32 tiles. Repeat open surfaces on both axes. Repeat sea_wall and shingle_edge horizontally, land above. |

## PNG and JSON

Use nearest-neighbour scaling and disable mipmaps. Read catalog.json for file paths, frame dimensions, frame count, playback rate and suggested anchors in pixels from the top left. For animations, crop frames from left to right with no spacing. Take the first frame if you need a still image. Use the anchor as a suggestion for ground placement.

## Godot 4

Copy the entire Tidehaven folder into your project. After import, open godot/harbour.tscn. The 960 × 544 scene is a layout example. Add it to a scene with an appropriate camera or set the viewport dimensions accordingly. To use a single animation, assign its .tres file to AnimatedSprite2D.sprite_frames and play default. Keep the relative paths to the PNG files. The example contains no scripts or collisions.

## Production

A standalone set drawn from new geometric primitives and custom palettes in Python with Pillow. No assets from other packs or games were used, and no image-generating AI.

## Licence

You may use these assets in unlimited commercial and non-commercial games and projects, and edit them as you like.
Credit is not required, but always appreciated. You may not resell, share or redistribute the assets themselves
(edited or not), alone or as part of another asset pack, and you may not use them to train AI models.
