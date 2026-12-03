# BalloonLift

[![build](https://github.com/ImLele69/BalloonLift/actions/workflows/build.yml/badge.svg)](https://github.com/ImLele69/BalloonLift/actions/workflows/build.yml)

A Paper plugin that ties a few hundred balloons to the chimney of any build, rips it off the ground and
flies it along a path, with a player sitting on the porch. No resource pack, no client mods, it's all block
displays

![a house lifting off](docs/liftoff.gif)

Paper 1.21.8, Java 21, API only (no NMS), so it also runs on Purpur and the other forks

> **Status: alpha (0.1.0).** I've flown a 2700 block house with 230 balloons on it in game and recorded
> it, that part works. Stuff like a server restart mid flight hasn't been tested much, the house is safe on
> disk but the blocks stay gone until you run `/balloon reset`

## How it plays

1. stand in front of the build and mark two corners with `/balloon pos1` and `/balloon pos2` (it takes the
   block you're looking at)
2. `/balloon save house` copies every block in between
3. look at the chimney and run `/balloon anchor house`, that's where the strings start
4. stand where the rider should be (the porch) and run `/balloon seat house`
5. walk the route and drop points with `/balloon path house add`, `show` draws it with particles
6. `/balloon launch house`

The balloons pop out of the chimney one after the other, the house creaks for a second and a half, tears off
in a cloud of dust and starts climbing. It speeds up gently, turns with the path, every balloon bobs on its
own and the whole thing sways a little. At the end of the path it just hangs there until you stop it.
`/balloon reset house` puts the blocks back so you can do it again

## Commands

| Command | What it does |
|---|---|
| `/balloon pos1` / `pos2` | corners of the build |
| `/balloon save <name>` | saves the blocks between the corners |
| `/balloon anchor <name>` | block the strings tie to |
| `/balloon seat <name>` | where the rider sits |
| `/balloon path <name> add\|undo\|clear\|list\|show` | the route |
| `/balloon launch <name> [player\|-]` | `-` launches it empty |
| `/balloon stop [name]` | removes the flying displays |
| `/balloon reset <name>` | puts the build back in the world |
| `/balloon list`, `/balloon reload` | |

Everything works from the console too, with coordinates instead of looking at blocks:
`save <name> <world> x1 y1 z1 x2 y2 z2`, `anchor <name> x y z`, `seat <name> x y z`, `path <name> add x y z`.
Permission is `balloonlift.admin`, ops have it by default

## Config

Balloon count, cluster size and height, colors, string width, how long inflating and creaking take, speed,
climb, how fast it turns, bob and sway. The defaults suit a small house; the one in the gif used 230 balloons
with a cluster radius of 10 and a height of 22

## How it works

Every block of the build becomes a `BlockDisplay`, every balloon is three stretched boxes crossed into
something roundish, every string is a very thin box rotated from the chimney to the bottom of its balloon.

Nothing gets teleported per block. All the displays ride invisible `ItemDisplay` roots that sit exactly on
the seat, and moving the house means teleporting the roots with `RETAIN_PASSENGERS` and a teleport duration
of 3 ticks, so the client smooths it. The rider rides the first root, that's also why the seat is the pivot.
Rotation and sway are display transformations around the seat, sent every 4 ticks with a matching
interpolation duration, the client fills in the rest

The path is a centripetal Catmull-Rom spline, sampled densely and walked by distance, so the speed stays the
same on long and short segments. The heading follows the horizontal tangent with a cap on how fast it can
turn, so a sharp corner in the path becomes a slow wide turn

Inflating costs one packet per balloon. Each balloon spawns at the chimney scaled to almost nothing and gets
its final transformation right after with a staggered interpolation delay, the client does the animation

## Things I ran into

- one root with 3000 passengers freezes the client. the first version had a single root. every
  `addPassenger` sends the full passenger list again, and the client, for each entry, walks the vehicle's
  passengers through a stream. with a few thousand displays it never catches up, the game hangs at 100% on
  the render thread with the GPU idle. now a root takes at most 64 displays and a new one spawns
  when it's full
- lighting. a display takes the light of the block it's in, and since they all sit on the seat the house
  went dark as soon as the seat ended up under a roof. the flying parts get a fixed brightness (configurable,
  `-1` uses the world light)
- hidden blocks. blocks with an occluding block on all six sides are skipped, nobody sees them anyway.
  on a hollow house it doesn't save much, on a solid build it does
- the house is most of the packets. balloons get updated every 4 ticks, the house every 12. you can't tell
  the difference and the house sends a third of the packets it used to

## Limits

- chests, signs, beds, banners and heads don't show up in flight. the client draws them as block entities and
  a block display doesn't. they come back with `reset`
- no collision while flying, you can't walk around on the house. the rider sits and can't get off until it stops
- the build is removed from the world while it flies and only comes back with `reset`, there's no landing yet
- only one rider

## Build

```bash
./gradlew build
```

The jar ends up in `build/libs/`. Needs JDK 21. `./gradlew test` runs the spline tests

## Credits

The house in the gif is the Up house by Claire1593 from Planet Minecraft, used with her permission. It's not part of this repo

## License

MIT
