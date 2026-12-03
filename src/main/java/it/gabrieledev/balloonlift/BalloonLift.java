package it.gabrieledev.balloonlift;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

public final class BalloonLift extends JavaPlugin implements TabExecutor, Listener {

    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final List<String> SUBCOMMANDS = List.of(
            "pos1", "pos2", "save", "anchor", "seat", "path", "launch", "stop", "reset", "list", "reload");

    private final Map<String, Shape> shapes = new HashMap<>();
    private final Map<String, Flight> flights = new HashMap<>();
    private final Map<UUID, Location[]> selections = new HashMap<>();
    private Settings settings;
    private File shapeDir;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = Settings.from(getConfig());
        shapeDir = new File(getDataFolder(), "shapes");
        shapeDir.mkdirs();
        loadShapes();
        getCommand("balloon").setExecutor(this);
        getCommand("balloon").setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onDisable() {
        for (Flight f : new ArrayList<>(flights.values())) {
            f.stop();
        }
        flights.clear();
    }

    void end(Flight flight) {
        flight.stop();
        flights.remove(flight.shape().name());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "pos1", "pos2" -> select(player(sender), sub.equals("pos1") ? 0 : 1);
                case "save" -> {
                    if (args.length >= 9) {
                        saveAt(sender, name(args, 1), args);
                    } else {
                        save(player(sender), name(args, 1));
                    }
                }
                case "anchor" -> {
                    Shape shape = shape(args, 1);
                    if (args.length >= 5) {
                        setAnchor(sender, shape, coords(args, 2).add(new Vector(0.5, 1, 0.5)));
                    } else {
                        anchor(player(sender), shape);
                    }
                }
                case "seat" -> {
                    Shape shape = shape(args, 1);
                    if (args.length >= 5) {
                        shape.seat(coords(args, 2).subtract(shape.origin()));
                        store(shape);
                        sender.sendMessage("Seat set.");
                    } else {
                        seat(player(sender), shape);
                    }
                }
                case "path" -> path(sender, shape(args, 1), args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "list", args);
                case "launch" -> launch(sender, shape(args, 1), args.length > 2 ? args[2] : null);
                case "stop" -> stop(sender, args.length > 1 ? args[1] : null);
                case "reset" -> reset(sender, shape(args, 1));
                case "list" -> sender.sendMessage("Structures: " + (shapes.isEmpty() ? "none" : String.join(", ", shapes.keySet())));
                case "reload" -> {
                    reloadConfig();
                    settings = Settings.from(getConfig());
                    sender.sendMessage("Config reloaded.");
                }
                default -> help(sender);
            }
        } catch (IllegalArgumentException e) {
            sender.sendMessage("§c" + e.getMessage());
        }
        return true;
    }

    private void select(Player p, int which) {
        Block target = p.getTargetBlockExact(30);
        Location at = target != null ? target.getLocation() : p.getLocation().getBlock().getLocation();
        selections.computeIfAbsent(p.getUniqueId(), k -> new Location[2])[which] = at;
        p.sendMessage("Corner " + (which + 1) + ": " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ());
    }

    private void save(Player p, String name) {
        Location[] sel = selections.get(p.getUniqueId());
        if (sel == null || sel[0] == null || sel[1] == null) {
            throw new IllegalArgumentException("Mark both corners first with /balloon pos1 and pos2.");
        }
        if (!sel[0].getWorld().equals(sel[1].getWorld())) {
            throw new IllegalArgumentException("The two corners are in different worlds.");
        }
        if (flights.containsKey(name)) {
            throw new IllegalArgumentException("That structure is flying, stop it first.");
        }
        Shape shape = Shape.capture(name, sel[0], sel[1], settings.maxBlocks());
        Shape old = shapes.get(name);
        if (old != null && old.bukkitWorld() == shape.bukkitWorld()) {
            shape.path().addAll(old.path());
        }
        store(shape);
        p.sendMessage("Saved " + name + ", " + shape.parts().size() + " blocks. Now /balloon anchor and /balloon seat.");
    }

    private void anchor(Player p, Shape shape) {
        Block target = p.getTargetBlockExact(30);
        if (target == null) {
            throw new IllegalArgumentException("Look at the block the strings tie to (the chimney).");
        }
        setAnchor(p, shape, target.getLocation().toVector().add(new Vector(0.5, 1, 0.5)));
    }

    private void setAnchor(CommandSender sender, Shape shape, Vector world) {
        shape.anchor(world.clone().subtract(shape.origin()));
        store(shape);
        sender.sendMessage("Strings tied at " + world.getX() + " " + world.getY() + " " + world.getZ() + ".");
    }

    private void saveAt(CommandSender sender, String name, String[] args) {
        World world = Bukkit.getWorld(args[2]);
        if (world == null) {
            throw new IllegalArgumentException("Unknown world: " + args[2]);
        }
        Location a = coords(args, 3).toLocation(world);
        Location b = coords(args, 6).toLocation(world);
        Shape shape = Shape.capture(name, a, b, settings.maxBlocks());
        store(shape);
        sender.sendMessage("Saved " + name + ", " + shape.parts().size() + " blocks.");
    }

    private void seat(Player p, Shape shape) {
        shape.seat(p.getLocation().toVector().subtract(shape.origin()));
        store(shape);
        p.sendMessage("Seat set where you stand.");
    }

    private void path(CommandSender sender, Shape shape, String action, String[] args) {
        switch (action) {
            case "add" -> {
                if (args.length >= 6) {
                    shape.path().add(coords(args, 3));
                    store(shape);
                    sender.sendMessage("Added point " + shape.path().size() + ".");
                    return;
                }
                Player p = player(sender);
                if (!p.getWorld().equals(shape.bukkitWorld())) {
                    throw new IllegalArgumentException("The path has to be in the same world as the structure.");
                }
                shape.path().add(p.getLocation().toVector());
                store(shape);
                sender.sendMessage("Added point " + shape.path().size() + ".");
            }
            case "undo" -> {
                if (!shape.path().isEmpty()) {
                    shape.path().remove(shape.path().size() - 1);
                    store(shape);
                }
                sender.sendMessage("Points: " + shape.path().size() + ".");
            }
            case "clear" -> {
                shape.path().clear();
                store(shape);
                sender.sendMessage("Path cleared.");
            }
            case "show" -> showPath(shape);
            default -> {
                sender.sendMessage("Path of " + shape.name() + ": " + shape.path().size() + " points.");
                for (int i = 0; i < shape.path().size(); i++) {
                    Vector v = shape.path().get(i);
                    sender.sendMessage(" " + (i + 1) + ") " + v.getBlockX() + " " + v.getBlockY() + " " + v.getBlockZ());
                }
            }
        }
    }

    private void showPath(Shape shape) {
        Vector start = shape.origin().add(shape.seat());
        List<Vector> points = new ArrayList<>();
        points.add(start.clone());
        points.add(start.clone().add(new Vector(0, settings.rise(), 0)));
        points.addAll(shape.path());
        Spline spline = new Spline(points);
        new BukkitRunnable() {
            int runs;

            @Override
            public void run() {
                for (double d = 0; d < spline.length(); d += 0.75) {
                    shape.bukkitWorld().spawnParticle(Particle.END_ROD, spline.at(d).toLocation(shape.bukkitWorld()), 1, 0, 0, 0, 0);
                }
                if (++runs >= 20) {
                    cancel();
                }
            }
        }.runTaskTimer(this, 0, 10);
    }

    private void launch(CommandSender sender, Shape shape, String riderName) {
        if (flights.containsKey(shape.name())) {
            throw new IllegalArgumentException("Already flying.");
        }
        if (shape.bukkitWorld() == null) {
            throw new IllegalArgumentException("The structure's world isn't loaded.");
        }
        Player rider = null;
        if (riderName != null && !riderName.equals("-")) {
            rider = Bukkit.getPlayerExact(riderName);
            if (rider == null) {
                throw new IllegalArgumentException("Unknown player: " + riderName);
            }
        } else if (riderName == null && sender instanceof Player p) {
            rider = p;
        }
        if (rider != null && !shape.hasSeat()) {
            throw new IllegalArgumentException("Set a seat with /balloon seat, or launch without a rider: /balloon launch " + shape.name() + " -");
        }
        for (Flight f : flights.values()) {
            if (rider != null && f.carries(rider)) {
                throw new IllegalArgumentException(rider.getName() + " is already on another structure.");
            }
        }
        Flight flight = new Flight(this, shape, settings, rider);
        flights.put(shape.name(), flight);
        flight.start();
        sender.sendMessage("Lift off.");
    }

    private void stop(CommandSender sender, String name) {
        List<Flight> targets = new ArrayList<>();
        if (name == null) {
            targets.addAll(flights.values());
        } else if (flights.containsKey(name)) {
            targets.add(flights.get(name));
        }
        for (Flight f : targets) {
            end(f);
        }
        sender.sendMessage(targets.isEmpty() ? "Nothing is flying." : "Stopped " + targets.size() + ". Put the structure back with /balloon reset <name>.");
    }

    private void reset(CommandSender sender, Shape shape) {
        Flight f = flights.get(shape.name());
        if (f != null) {
            end(f);
        }
        shape.restoreToWorld();
        sender.sendMessage(shape.name() + " is back where it was.");
    }

    @EventHandler
    public void onDismount(EntityDismountEvent event) {
        if (event.getEntity() instanceof Player p) {
            for (Flight f : flights.values()) {
                if (f.carries(p) && !f.stopping()) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        for (Flight f : new ArrayList<>(flights.values())) {
            if (f.carries(event.getPlayer())) {
                end(f);
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(SUBCOMMANDS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && !sub.startsWith("pos") && !sub.equals("list") && !sub.equals("reload")) {
            return filter(new ArrayList<>(sub.equals("stop") ? flights.keySet() : shapes.keySet()), args[1]);
        }
        if (args.length == 3 && sub.equals("path")) {
            return filter(List.of("add", "undo", "clear", "list", "show"), args[2]);
        }
        if (args.length == 3 && sub.equals("launch")) {
            List<String> names = new ArrayList<>(List.of("-"));
            Bukkit.getOnlinePlayers().forEach(p -> names.add(p.getName()));
            return filter(names, args[2]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(lower)).sorted().toList();
    }

    private void help(CommandSender s) {
        s.sendMessage("/balloon pos1 | pos2  look at a corner of the structure");
        s.sendMessage("/balloon save <name>  save the blocks between the corners");
        s.sendMessage("/balloon anchor <name>  look at the chimney, the strings start there");
        s.sendMessage("/balloon seat <name>  the rider starts where you stand");
        s.sendMessage("/balloon path <name> add | undo | clear | list | show");
        s.sendMessage("/balloon launch <name> [player | -]");
        s.sendMessage("/balloon stop [name]   /balloon reset <name>");
        s.sendMessage("From the console: save <name> <world> x1 y1 z1 x2 y2 z2, anchor|seat <name> x y z, path <name> add x y z");
    }

    private static Player player(CommandSender sender) {
        if (sender instanceof Player p) {
            return p;
        }
        throw new IllegalArgumentException("Players only.");
    }

    private static Vector coords(String[] args, int i) {
        if (args.length < i + 3) {
            throw new IllegalArgumentException("Need three coordinates.");
        }
        try {
            return new Vector(Double.parseDouble(args[i]), Double.parseDouble(args[i + 1]), Double.parseDouble(args[i + 2]));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Bad coordinates.");
        }
    }

    private static String name(String[] args, int i) {
        if (args.length <= i) {
            throw new IllegalArgumentException("Missing name.");
        }
        String name = args[i].toLowerCase(Locale.ROOT);
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Bad name: letters, digits, _ and -, up to 32.");
        }
        return name;
    }

    private Shape shape(String[] args, int i) {
        String name = name(args, i);
        Shape shape = shapes.get(name);
        if (shape == null) {
            throw new IllegalArgumentException("No structure called " + name + ".");
        }
        return shape;
    }

    private void store(Shape shape) {
        shapes.put(shape.name(), shape);
        try {
            shape.save(new File(shapeDir, shape.name() + ".yml"));
        } catch (IOException e) {
            throw new IllegalArgumentException("Save failed: " + e.getMessage());
        }
    }

    private void loadShapes() {
        File[] files = shapeDir.listFiles((dir, n) -> n.endsWith(".yml"));
        if (files == null) {
            return;
        }
        for (File f : files) {
            try {
                Shape s = Shape.load(f);
                shapes.put(s.name(), s);
            } catch (RuntimeException e) {
                getLogger().warning("Can't read " + f.getName() + ": " + e.getMessage());
            }
        }
    }
}
