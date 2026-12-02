package it.gabrieledev.balloonlift;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

// block offsets, anchor and seat are relative to origin, the min corner of the selection.
// path points are absolute coordinates in the same world
public final class Shape {

    public record Part(int dx, int dy, int dz, BlockData data) {
    }

    private final String name;
    private final String world;
    private final Vector origin;
    private final List<Part> parts;
    private final Vector size;
    private Vector anchor;
    private Vector seat;
    private final List<Vector> path = new ArrayList<>();

    private Shape(String name, String world, Vector origin, Vector size, List<Part> parts) {
        this.name = name;
        this.world = world;
        this.origin = origin;
        this.size = size;
        this.parts = parts;
    }

    public static Shape capture(String name, Location a, Location b, int maxBlocks) {
        World w = a.getWorld();
        int x0 = Math.min(a.getBlockX(), b.getBlockX()), x1 = Math.max(a.getBlockX(), b.getBlockX());
        int y0 = Math.min(a.getBlockY(), b.getBlockY()), y1 = Math.max(a.getBlockY(), b.getBlockY());
        int z0 = Math.min(a.getBlockZ(), b.getBlockZ()), z1 = Math.max(a.getBlockZ(), b.getBlockZ());
        List<Part> parts = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    Block block = w.getBlockAt(x, y, z);
                    if (block.getType().isAir()) {
                        continue;
                    }
                    if (parts.size() >= maxBlocks) {
                        throw new IllegalArgumentException("too many blocks (max " + maxBlocks + ")");
                    }
                    parts.add(new Part(x - x0, y - y0, z - z0, block.getBlockData()));
                }
            }
        }
        Vector size = new Vector(x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1);
        Shape shape = new Shape(name, w.getName(), new Vector(x0, y0, z0), size, parts);
        shape.anchor = new Vector(size.getX() / 2, size.getY(), size.getZ() / 2);
        return shape;
    }

    public static Shape load(File file) {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        List<Part> parts = new ArrayList<>();
        for (String line : yml.getStringList("blocks")) {
            String[] f = line.split(" ", 4);
            parts.add(new Part(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]),
                    Bukkit.createBlockData(f[3])));
        }
        Shape shape = new Shape(yml.getString("name"), yml.getString("world"), yml.getVector("origin"),
                yml.getVector("size"), parts);
        shape.anchor = yml.getVector("anchor");
        shape.seat = yml.getVector("seat");
        for (Object o : yml.getList("path", List.of())) {
            if (o instanceof Vector v) {
                shape.path.add(v);
            }
        }
        return shape;
    }

    public void save(File file) throws IOException {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("name", name);
        yml.set("world", world);
        yml.set("origin", origin);
        yml.set("size", size);
        yml.set("anchor", anchor);
        yml.set("seat", seat);
        yml.set("path", path);
        List<String> lines = new ArrayList<>(parts.size());
        for (Part p : parts) {
            lines.add(p.dx + " " + p.dy + " " + p.dz + " " + p.data.getAsString());
        }
        yml.set("blocks", lines);
        yml.save(file);
    }

    public World bukkitWorld() {
        return Bukkit.getWorld(world);
    }

    public void clearFromWorld() {
        World w = bukkitWorld();
        for (Part p : parts) {
            w.getBlockAt(origin.getBlockX() + p.dx, origin.getBlockY() + p.dy, origin.getBlockZ() + p.dz)
                    .setType(Material.AIR, false);
        }
    }

    public void restoreToWorld() {
        World w = bukkitWorld();
        for (Part p : parts) {
            w.getBlockAt(origin.getBlockX() + p.dx, origin.getBlockY() + p.dy, origin.getBlockZ() + p.dz)
                    .setBlockData(p.data, false);
        }
    }

    public String name() {
        return name;
    }

    public Vector origin() {
        return origin.clone();
    }

    public Vector size() {
        return size.clone();
    }

    public List<Part> parts() {
        return parts;
    }

    public Vector anchor() {
        return anchor.clone();
    }

    public void anchor(Vector relative) {
        this.anchor = relative;
    }

    // centre of the floor when no seat was set
    public Vector seat() {
        return seat != null ? seat.clone() : new Vector(size.getX() / 2, 1, size.getZ() / 2);
    }

    public boolean hasSeat() {
        return seat != null;
    }

    public void seat(Vector relative) {
        this.seat = relative;
    }

    public List<Vector> path() {
        return path;
    }
}
