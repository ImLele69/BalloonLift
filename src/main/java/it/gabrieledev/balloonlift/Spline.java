package it.gabrieledev.balloonlift;

import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

// centripetal catmull-rom through the points, sampled densely so it can be walked at constant speed
final class Spline {

    private static final int SAMPLES_PER_SEGMENT = 32;

    private final List<Vector> samples = new ArrayList<>();
    private final List<Double> distance = new ArrayList<>();

    Spline(List<Vector> points) {
        if (points.size() < 2) {
            throw new IllegalArgumentException("need at least two points");
        }
        List<Vector> p = new ArrayList<>(points.size() + 2);
        p.add(points.get(0).clone().multiply(2).subtract(points.get(1)));
        p.addAll(points);
        Vector last = points.get(points.size() - 1);
        p.add(last.clone().multiply(2).subtract(points.get(points.size() - 2)));

        samples.add(points.get(0).clone());
        distance.add(0.0);
        for (int i = 1; i < p.size() - 2; i++) {
            for (int s = 1; s <= SAMPLES_PER_SEGMENT; s++) {
                Vector v = segment(p.get(i - 1), p.get(i), p.get(i + 1), p.get(i + 2), s / (double) SAMPLES_PER_SEGMENT);
                distance.add(distance.get(distance.size() - 1) + v.distance(samples.get(samples.size() - 1)));
                samples.add(v);
            }
        }
    }

    double length() {
        return distance.get(distance.size() - 1);
    }

    Vector at(double d) {
        d = Math.max(0, Math.min(length(), d));
        int i = index(d);
        if (i >= samples.size() - 1) {
            return samples.get(samples.size() - 1).clone();
        }
        double span = distance.get(i + 1) - distance.get(i);
        double t = span <= 1e-9 ? 0 : (d - distance.get(i)) / span;
        Vector a = samples.get(i), b = samples.get(i + 1);
        return a.clone().add(b.clone().subtract(a).multiply(t));
    }

    Vector tangent(double d) {
        Vector a = at(Math.max(0, d - 0.5));
        Vector b = at(Math.min(length(), d + 0.5));
        return b.subtract(a);
    }

    private int index(double d) {
        int lo = 0, hi = distance.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (distance.get(mid) <= d) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    private static Vector segment(Vector p0, Vector p1, Vector p2, Vector p3, double t) {
        double t0 = 0;
        double t1 = t0 + knot(p0, p1);
        double t2 = t1 + knot(p1, p2);
        double t3 = t2 + knot(p2, p3);
        double u = t1 + (t2 - t1) * t;
        Vector a1 = lerp(p0, p1, t0, t1, u);
        Vector a2 = lerp(p1, p2, t1, t2, u);
        Vector a3 = lerp(p2, p3, t2, t3, u);
        Vector b1 = lerp(a1, a2, t0, t2, u);
        Vector b2 = lerp(a2, a3, t1, t3, u);
        return lerp(b1, b2, t1, t2, u);
    }

    // square root of the distance, that's the centripetal part. the uniform version draws loops nobody asked for
    private static double knot(Vector a, Vector b) {
        return Math.max(1e-4, Math.sqrt(a.distance(b)));
    }

    private static Vector lerp(Vector a, Vector b, double ta, double tb, double u) {
        double w = (u - ta) / (tb - ta);
        return a.clone().multiply(1 - w).add(b.clone().multiply(w));
    }
}
