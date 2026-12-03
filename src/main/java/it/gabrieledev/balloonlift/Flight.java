package it.gabrieledev.balloonlift;

import io.papermc.paper.entity.TeleportFlag;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Random;

// one take: balloons grow out of the anchor, the structure tears off the ground and follows the path.
// every display rides an invisible root sitting on the seat, so moving the whole thing is one teleport per root
// per tick, rotation and sway are display transformations around the seat.
// a root carries at most PER_ROOT displays: each mount resends the root's whole passenger list and the client
// does work proportional to that list for every entry in it, thousands of passengers on one root freeze it
final class Flight {

    private record HousePart(BlockDisplay display, Vector3f offset) {
    }

    private record Balloon(BlockDisplay[] boxes, Vector3f[] boxSizes, BlockDisplay string, Vector3f centre,
                           float size, float phase) {
    }

    private static final float INFLATE_TRAVEL = 15;
    // 64, because 3700 turned a perfectly good gaming pc into a space heater
    private static final int PER_ROOT = 64;

    private final BalloonLift plugin;
    private final Shape shape;
    private final Settings cfg;
    private final World world;
    private final Player rider;
    private final Vector rootStart;
    private final Vector3f anchor;
    private final Random random;

    private ItemDisplay root;
    private final List<ItemDisplay> roots = new ArrayList<>();
    private final List<HousePart> house = new ArrayList<>();
    private final List<Balloon> balloons = new ArrayList<>();
    private BukkitTask task;
    private boolean stopping;

    private int tick;
    private final int inflateEnd;
    private final int strainEnd;
    private Spline spline;
    private double travelled;
    private float yaw;
    private Vector heading;

    Flight(BalloonLift plugin, Shape shape, Settings cfg, Player rider) {
        this.plugin = plugin;
        this.shape = shape;
        this.cfg = cfg;
        this.world = shape.bukkitWorld();
        this.rider = rider;
        this.rootStart = shape.origin().add(shape.seat());
        this.anchor = vec(shape.origin().add(shape.anchor()).subtract(rootStart));
        this.random = new Random(shape.name().hashCode());
        this.inflateEnd = 2 + cfg.inflateTicks() + (int) INFLATE_TRAVEL;
        this.strainEnd = inflateEnd + cfg.strainTicks();
    }

    void start() {
        Location at = rootStart.toLocation(world);
        root = newRoot(at);
        spawnBalloons();
        if (rider != null) {
            rider.teleport(at.clone().setDirection(rider.getLocation().getDirection()));
            root.addPassenger(rider);
        }

        List<Vector> points = new ArrayList<>();
        points.add(rootStart.clone());
        points.add(rootStart.clone().add(new Vector(0, cfg.rise(), 0)));
        points.addAll(shape.path());
        spline = new Spline(points);

        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    boolean carries(Player player) {
        return player.equals(rider);
    }

    boolean stopping() {
        return stopping;
    }

    Shape shape() {
        return shape;
    }

    void stop() {
        stopping = true;
        if (task != null) {
            task.cancel();
        }
        for (ItemDisplay r : roots) {
            r.eject();
            r.remove();
        }
        for (HousePart p : house) {
            p.display.remove();
        }
        for (Balloon b : balloons) {
            for (BlockDisplay box : b.boxes) {
                box.remove();
            }
            b.string.remove();
        }
        if (rider != null && rider.isOnline()) {
            rider.setFallDistance(0);
        }
    }

    private void tick() {
        tick++;
        if (!root.isValid()) {
            plugin.end(this);
            return;
        }
        if (tick == 2) {
            inflate();
        } else if (tick < inflateEnd) {
            if (tick % 3 == 0) {
                world.playSound(anchorLocation(), Sound.ENTITY_ITEM_PICKUP, 0.6f, 0.6f + random.nextFloat() * 0.8f);
            }
        } else if (tick == inflateEnd) {
            tearOff();
        } else if (tick < strainEnd) {
            if (tick % 2 == 0) {
                Quaternionf shake = new Quaternionf()
                        .rotateX((random.nextFloat() - 0.5f) * 0.04f)
                        .rotateZ((random.nextFloat() - 0.5f) * 0.04f);
                pose(shake, 2);
            }
            if (tick % 6 == 0) {
                world.playSound(root.getLocation(), Sound.BLOCK_WOOD_HIT, 1f, 0.5f + random.nextFloat() * 0.3f);
            }
        } else {
            fly();
        }
    }

    private void fly() {
        int since = tick - strainEnd;
        double ramp = Math.min(1, since / (double) cfg.accelTicks());
        double eased = ramp * ramp * (3 - 2 * ramp);
        travelled = Math.min(spline.length(), travelled + cfg.speed() * Math.max(0.05, eased));

        Vector tangent = spline.tangent(travelled);
        Vector flat = new Vector(tangent.getX(), 0, tangent.getZ());
        if (flat.lengthSquared() > 0.04) {
            if (heading == null) {
                heading = flat.normalize();
            } else {
                Vector f = flat.normalize();
                float target = (float) Math.atan2(heading.getZ() * f.getX() - heading.getX() * f.getZ(),
                        heading.getX() * f.getX() + heading.getZ() * f.getZ());
                float diff = wrap(target - yaw);
                float max = (float) cfg.turnRadPerTick();
                yaw += Math.max(-max, Math.min(max, diff));
            }
        }

        double t = tick / 20.0;
        Vector pos = spline.at(travelled).add(new Vector(0, cfg.bob() * Math.sin(t * 1.3), 0));
        Location to = pos.toLocation(world);
        for (ItemDisplay r : roots) {
            r.teleport(to, TeleportFlag.EntityState.RETAIN_PASSENGERS);
        }

        if (since % cfg.updateTicks() == 0) {
            float sway = (float) cfg.swayRad();
            Quaternionf q = new Quaternionf()
                    .rotateY(yaw)
                    .rotateX(sway * (float) Math.sin(t * 0.9))
                    .rotateZ(sway * (float) Math.sin(t * 0.7 + 1));
            int houseEvery = cfg.updateTicks() * cfg.houseUpdateEvery();
            boolean withHouse = since % houseEvery == 0;
            pose(q, withHouse ? houseEvery : cfg.updateTicks(), withHouse);
        }
    }

    private void spawnBalloons() {
        Vector3f centre = new Vector3f(anchor).add(0, (float) cfg.clusterHeight(), 0);
        List<Vector3f> placed = new ArrayList<>();
        List<Float> sizes = new ArrayList<>();
        int attempts = cfg.balloonCount() * 60;
        // rejection sampling: throw darts at an ellipsoid until enough of them stick. elegant? no. fast enough? yes
        while (placed.size() < cfg.balloonCount() && attempts-- > 0) {
            float x = (random.nextFloat() * 2 - 1), y = (random.nextFloat() * 2 - 1), z = (random.nextFloat() * 2 - 1);
            if (x * x + y * y + z * z > 1) {
                continue;
            }
            Vector3f p = new Vector3f(x * (float) cfg.radius(), y * (float) cfg.verticalRadius(), z * (float) cfg.radius())
                    .add(centre);
            float size = (float) (cfg.sizeMin() + random.nextDouble() * (cfg.sizeMax() - cfg.sizeMin()));
            boolean free = true;
            for (int i = 0; i < placed.size() && free; i++) {
                free = placed.get(i).distance(p) > 0.75f * (size + sizes.get(i)) / 2;
            }
            if (free) {
                placed.add(p);
                sizes.add(size);
            }
        }

        Location at = root.getLocation();
        for (int i = 0; i < placed.size(); i++) {
            float s = sizes.get(i);
            BlockData colour = cfg.colors().get(random.nextInt(cfg.colors().size())).createBlockData();
            // three stretched boxes in a cross. it's a sphere if you squint, and trust me, you will squint
            Vector3f[] boxSizes = {
                    new Vector3f(0.75f, 1f, 0.75f).mul(s),
                    new Vector3f(1f, 0.75f, 0.75f).mul(s),
                    new Vector3f(0.75f, 0.75f, 1f).mul(s)
            };
            BlockDisplay[] boxes = new BlockDisplay[3];
            for (int k = 0; k < 3; k++) {
                Transformation seed = new Transformation(new Vector3f(anchor), new Quaternionf(),
                        new Vector3f(boxSizes[k]).mul(0.02f), new Quaternionf());
                boxes[k] = part(at, colour, seed);
            }
            Vector3f c = placed.get(i);
            Transformation stringSeed = stringPose(new Quaternionf(), c, s, 0.01f);
            BlockDisplay string = part(at, cfg.stringBlock().createBlockData(), stringSeed);
            balloons.add(new Balloon(boxes, boxSizes, string, c, s, random.nextFloat() * 6.28f));
        }
    }

    private void inflate() {
        int n = balloons.size();
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < n; i++) {
            Balloon b = balloons.get(i);
            int delay = (int) (i * (long) cfg.inflateTicks() / Math.max(1, n));
            for (int k = 0; k < 3; k++) {
                apply(b.boxes[k], boxPose(q, b.centre, b.boxSizes[k]), delay, (int) INFLATE_TRAVEL);
            }
            apply(b.string, stringPose(q, b.centre, b.size, 1f), delay, (int) INFLATE_TRAVEL);
        }
    }

    private void tearOff() {
        Location at = root.getLocation();
        Vector origin = shape.origin();
        Set<Long> solid = new HashSet<>();
        for (Shape.Part p : shape.parts()) {
            if (p.data().getMaterial().isOccluding()) {
                solid.add(key(p.dx(), p.dy(), p.dz()));
            }
        }
        for (Shape.Part p : shape.parts()) {
            if (hidden(solid, p)) {
                continue;
            }
            Vector3f offset = vec(origin.clone().add(new Vector(p.dx(), p.dy(), p.dz())).subtract(rootStart));
            Transformation pose = new Transformation(new Vector3f(offset), new Quaternionf(), new Vector3f(1), new Quaternionf());
            house.add(new HousePart(part(at, p.data(), pose), offset));
        }
        // yes, this just deleted a house. it's on disk, /balloon reset brings it back, breathe
        shape.clearFromWorld();

        for (Shape.Part p : shape.parts()) {
            if (p.dy() == 0) {
                Location l = origin.clone().add(new Vector(p.dx() + 0.5, 0.2, p.dz() + 0.5)).toLocation(world);
                world.spawnParticle(Particle.BLOCK, l, 10, 0.4, 0.2, 0.4, p.data());
                world.spawnParticle(Particle.CLOUD, l, 1, 0.3, 0.1, 0.3, 0.02);
            }
        }
        world.playSound(at, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 1f, 0.6f);
        world.playSound(at, Sound.BLOCK_WOOD_BREAK, 1f, 0.5f);
    }

    private static boolean hidden(Set<Long> solid, Shape.Part p) {
        return solid.contains(key(p.dx() + 1, p.dy(), p.dz())) && solid.contains(key(p.dx() - 1, p.dy(), p.dz()))
                && solid.contains(key(p.dx(), p.dy() + 1, p.dz())) && solid.contains(key(p.dx(), p.dy() - 1, p.dz()))
                && solid.contains(key(p.dx(), p.dy(), p.dz() + 1)) && solid.contains(key(p.dx(), p.dy(), p.dz() - 1));
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (y & 0x1FFFFF) << 21) | (z & 0x1FFFFF);
    }

    private void pose(Quaternionf q, int duration) {
        pose(q, duration, true);
    }

    // the house is most of the entities, it can skip a sway update and catch up on the next one
    private void pose(Quaternionf q, int duration, boolean withHouse) {
        if (withHouse) {
            for (HousePart p : house) {
                apply(p.display, new Transformation(q.transform(new Vector3f(p.offset)), new Quaternionf(q), new Vector3f(1),
                        new Quaternionf()), 0, duration);
            }
        }
        float t = tick / 20f;
        for (Balloon b : balloons) {
            Vector3f c = new Vector3f(b.centre).add(
                    0.08f * (float) Math.sin(t * 0.8f + b.phase),
                    (float) cfg.bob() * (float) Math.sin(t * 1.6f + b.phase),
                    0.08f * (float) Math.cos(t * 0.7f + b.phase));
            for (int k = 0; k < 3; k++) {
                apply(b.boxes[k], boxPose(q, c, b.boxSizes[k]), 0, duration);
            }
            apply(b.string, stringPose(q, c, b.size, 1f), 0, duration);
        }
    }

    private Transformation boxPose(Quaternionf q, Vector3f centre, Vector3f size) {
        Vector3f corner = new Vector3f(centre).sub(new Vector3f(size).mul(0.5f));
        return new Transformation(q.transform(corner), new Quaternionf(q), new Vector3f(size), new Quaternionf());
    }

    // thin box from the anchor to the bottom of the balloon, grow scales its length
    private Transformation stringPose(Quaternionf q, Vector3f centre, float size, float grow) {
        Vector3f end = new Vector3f(centre).sub(0, size * 0.5f, 0);
        Vector3f dir = new Vector3f(end).sub(anchor);
        float length = Math.max(0.01f, dir.length());
        Quaternionf r = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir.normalize());
        float w = cfg.stringWidth();
        Vector3f base = new Vector3f(anchor).add(r.transform(new Vector3f(-w / 2, 0, -w / 2)));
        return new Transformation(q.transform(base), new Quaternionf(q).mul(r), new Vector3f(w, length * grow, w),
                new Quaternionf());
    }

    private BlockDisplay part(Location at, BlockData data, Transformation pose) {
        BlockDisplay d = world.spawn(at, BlockDisplay.class, e -> {
            e.setPersistent(false);
            e.setBlock(data);
            e.setTransformation(pose);
            e.setViewRange(cfg.viewRange());
            e.setShadowRadius(0);
            if (cfg.brightness() != null) {
                e.setBrightness(cfg.brightness());
            }
        });
        ItemDisplay carrier = roots.get(roots.size() - 1);
        if (carrier.getPassengers().size() >= PER_ROOT) {
            carrier = newRoot(root.getLocation());
        }
        carrier.addPassenger(d);
        return d;
    }

    private ItemDisplay newRoot(Location at) {
        ItemDisplay r = world.spawn(at, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setTeleportDuration(3);
        });
        roots.add(r);
        return r;
    }

    private static void apply(Display d, Transformation t, int delay, int duration) {
        d.setInterpolationDelay(delay);
        d.setInterpolationDuration(duration);
        d.setTransformation(t);
    }

    private Location anchorLocation() {
        return rootStart.clone().add(new Vector(anchor.x, anchor.y, anchor.z)).toLocation(world);
    }

    private static Vector3f vec(Vector v) {
        return new Vector3f((float) v.getX(), (float) v.getY(), (float) v.getZ());
    }

    // angles: the one bug that comes back in every single project
    private static float wrap(float a) {
        while (a > Math.PI) {
            a -= (float) (2 * Math.PI);
        }
        while (a < -Math.PI) {
            a += (float) (2 * Math.PI);
        }
        return a;
    }
}
