package it.gabrieledev.balloonlift;

import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SplineTest {

    @Test
    void straightLineHasItsLength() {
        Spline s = new Spline(List.of(new Vector(0, 0, 0), new Vector(10, 0, 0), new Vector(20, 0, 0)));
        assertEquals(20, s.length(), 1e-6);
        assertEquals(5, s.at(5).getX(), 1e-6);
        assertEquals(0, s.at(5).getY(), 1e-6);
    }

    @Test
    void walksThroughEveryPoint() {
        List<Vector> points = List.of(new Vector(0, 64, 0), new Vector(0, 70, 0), new Vector(12, 76, 8), new Vector(30, 80, -4));
        Spline s = new Spline(points);
        for (Vector p : points) {
            double best = Double.MAX_VALUE;
            for (double d = 0; d <= s.length(); d += 0.05) {
                best = Math.min(best, s.at(d).distance(p));
            }
            assertTrue(best < 0.05, "missed " + p);
        }
    }

    @Test
    void clampsPastTheEnds() {
        Spline s = new Spline(List.of(new Vector(0, 0, 0), new Vector(0, 6, 0)));
        assertEquals(0, s.at(-3).getY(), 1e-6);
        assertEquals(6, s.at(s.length() + 10).getY(), 1e-6);
    }

    @Test
    void tangentPointsForward() {
        Spline s = new Spline(List.of(new Vector(0, 0, 0), new Vector(0, 0, 10)));
        assertTrue(s.tangent(5).getZ() > 0);
    }

    @Test
    void needsTwoPoints() {
        assertThrows(IllegalArgumentException.class, () -> new Spline(List.of(new Vector())));
    }
}
