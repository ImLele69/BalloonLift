package it.gabrieledev.balloonlift;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Display;

import java.util.ArrayList;
import java.util.List;

record Settings(
        int balloonCount,
        double clusterHeight,
        double radius,
        double verticalRadius,
        double sizeMin,
        double sizeMax,
        List<Material> colors,
        Material stringBlock,
        float stringWidth,
        int inflateTicks,
        int strainTicks,
        double speed,
        double rise,
        int accelTicks,
        double turnRadPerTick,
        double bob,
        double swayRad,
        int updateTicks,
        int houseUpdateEvery,
        Display.Brightness brightness,
        float viewRange,
        int maxBlocks) {

    static Settings from(ConfigurationSection c) {
        List<Material> colors = new ArrayList<>();
        for (String s : c.getStringList("balloons.colors")) {
            Material m = Material.matchMaterial(s);
            if (m != null && m.isBlock()) {
                colors.add(m);
            }
        }
        if (colors.isEmpty()) {
            colors.add(Material.RED_CONCRETE);
        }
        Material string = Material.matchMaterial(c.getString("balloons.string-block", "WHITE_CONCRETE"));
        int blockLight = c.getInt("brightness.block-light", 0);
        return new Settings(
                Math.max(1, c.getInt("balloons.count", 70)),
                c.getDouble("balloons.cluster-height", 9),
                c.getDouble("balloons.radius", 4.5),
                c.getDouble("balloons.vertical-radius", 3.5),
                c.getDouble("balloons.size-min", 0.9),
                c.getDouble("balloons.size-max", 1.35),
                colors,
                string != null ? string : Material.WHITE_CONCRETE,
                (float) c.getDouble("balloons.string-width", 0.035),
                ticks(c.getDouble("timing.inflate-seconds", 3)),
                ticks(c.getDouble("timing.strain-seconds", 1.5)),
                c.getDouble("flight.speed", 3) / 20.0,
                c.getDouble("flight.rise", 6),
                Math.max(1, ticks(c.getDouble("flight.accel-seconds", 4))),
                Math.toRadians(c.getDouble("flight.turn-degrees-per-second", 18)) / 20.0,
                c.getDouble("flight.bob", 0.15),
                Math.toRadians(c.getDouble("flight.sway-degrees", 1.5)),
                Math.max(1, c.getInt("flight.update-ticks", 4)),
                Math.max(1, c.getInt("flight.house-update-every", 3)),
                blockLight < 0 ? null : new Display.Brightness(blockLight, c.getInt("brightness.sky-light", 15)),
                (float) c.getDouble("view-range", 4),
                c.getInt("max-blocks", 20000));
    }

    private static int ticks(double seconds) {
        return (int) Math.round(seconds * 20);
    }
}
