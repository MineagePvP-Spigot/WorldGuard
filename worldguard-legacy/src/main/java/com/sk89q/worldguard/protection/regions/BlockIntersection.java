/*
 * WorldGuard, a suite of tools for Minecraft
 * Copyright (C) WorldGuard team and contributors
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sk89q.worldguard.protection.regions;

import com.sk89q.worldedit.BlockVector2D;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;

/** Exact block intersection and counting for closed polygon outlines. */
final class BlockIntersection {

    private static final BigInteger ONE = BigInteger.ONE;
    private static final BigInteger ZERO = BigInteger.ZERO;

    private BlockIntersection() {
    }

    static boolean containsSharedBlock(ProtectedRegion first, ProtectedRegion second,
                                       List<BlockVector2D> firstPoints, List<BlockVector2D> secondPoints) {
        long minX = Math.max(first.getMinimumPoint().getBlockX(), second.getMinimumPoint().getBlockX());
        long maxX = Math.min(first.getMaximumPoint().getBlockX(), second.getMaximumPoint().getBlockX());
        long minZ = Math.max(first.getMinimumPoint().getBlockZ(), second.getMinimumPoint().getBlockZ());
        long maxZ = Math.min(first.getMaximumPoint().getBlockZ(), second.getMaximumPoint().getBlockZ());
        boolean scanX = maxX - minX <= maxZ - minZ;
        long min = scanX ? minX : minZ;
        long max = scanX ? maxX : maxZ;
        if (min > max) {
            return false;
        }

        List<Edge> left = edges(firstPoints, scanX);
        List<Edge> right = edges(secondPoints, scanX);
        SortedSet<Long> cuts = new TreeSet<Long>();
        cuts.add(min);
        cuts.add(max + 1);
        if (max - min < 16) {
            // A chunk intersection needs at most sixteen scan lines.
            for (long column = min + 1; column <= max; column++) {
                cuts.add(column);
            }
        } else {
            addCuts(left, right, min, max, cuts);
        }

        long start = min;
        for (long next : cuts.tailSet(min + 1)) {
            long end = next - 1;
            List<Span> firstSpans = slice(left, start, start == end);
            List<Span> secondSpans = slice(right, start, start == end);
            for (Span a : firstSpans) {
                for (Span b : secondSpans) {
                    if (hasSharedBlock(a, b, start, end)) {
                        return true;
                    }
                }
            }
            start = next;
        }
        return false;
    }

    /**
     * Count the same lattice points as contains(), including the boundary. In each
     * strip between vertices and crossings, span order is constant. Merge touching
     * spans before counting so shared vertices and retraced edges count only once.
     * No loop depends on the width, height, or length of the region in blocks.
     */
    static int volume(List<BlockVector2D> points, long min, long max, long height) {
        List<Edge> edges = edges(points, true);
        SortedSet<Long> cuts = new TreeSet<Long>();
        cuts.add(min);
        cuts.add(max + 1);
        addCuts(edges, Collections.<Edge>emptyList(), min, max, cuts);
        BigInteger limit = BigInteger.valueOf(Integer.MAX_VALUE / height);
        BigInteger total = ZERO;
        long start = min;
        for (long next : cuts.tailSet(min + 1)) {
            final long column = start;
            List<Span> spans = slice(edges, start, next == start + 1);
            Collections.sort(spans, new Comparator<Span>() {
                @Override
                public int compare(Span a, Span b) {
                    return a.low.compareAt(b.low, column);
                }
            });
            Line low = null;
            Line high = null;
            for (Span span : spans) {
                if (high == null || span.low.compareAt(high, start) > 0) {
                    if (high != null) {
                        total = total.add(count(low, high, start, next - 1));
                    }
                    low = span.low;
                    high = span.high;
                } else if (span.high.compareAt(high, start) > 0) {
                    high = span.high;
                }
            }
            if (high != null) {
                total = total.add(count(low, high, start, next - 1));
            }
            if (total.compareTo(limit) > 0) {
                return Integer.MAX_VALUE;
            }
            start = next;
        }
        return (int) (total.longValue() * height);
    }

    private static List<Edge> edges(List<BlockVector2D> points, boolean scanX) {
        List<Edge> edges = new ArrayList<Edge>(points.size());
        for (int i = 0; i < points.size(); i++) {
            BlockVector2D a = points.get(i);
            BlockVector2D b = points.get((i + 1) % points.size());
            long ax = scanX ? a.getBlockX() : a.getBlockZ();
            long ay = scanX ? a.getBlockZ() : a.getBlockX();
            long bx = scanX ? b.getBlockX() : b.getBlockZ();
            long by = scanX ? b.getBlockZ() : b.getBlockX();
            edges.add(ax <= bx ? new Edge(ax, ay, bx, by) : new Edge(bx, by, ax, ay));
        }
        return edges;
    }

    private static void addCuts(List<Edge> left, List<Edge> right, long min, long max, SortedSet<Long> cuts) {
        List<Edge> all = new ArrayList<Edge>(left.size() + right.size());
        all.addAll(left);
        all.addAll(right);
        for (int i = 0; i < all.size(); i++) {
            Edge a = all.get(i);
            isolateColumn(a.start, min, max, cuts);
            isolateColumn(a.end, min, max, cuts);
            for (int j = i + 1; j < all.size(); j++) {
                Edge b = all.get(j);
                long overlapMin = Math.max(min, Math.max(a.start, b.start));
                long overlapMax = Math.min(max, Math.min(a.end, b.end));
                if (a.line == null || b.line == null || overlapMin >= overlapMax) {
                    continue;
                }
                BigInteger slope = a.line.slope.multiply(b.line.denominator)
                        .subtract(b.line.slope.multiply(a.line.denominator));
                if (slope.signum() == 0) {
                    continue;
                }
                BigInteger offset = b.line.offset.multiply(a.line.denominator)
                        .subtract(a.line.offset.multiply(b.line.denominator));
                if (slope.signum() < 0) {
                    offset = offset.negate();
                    slope = slope.negate();
                }
                BigInteger crossing = floorDivide(offset, slope);
                if (crossing.compareTo(BigInteger.valueOf(overlapMin)) >= 0
                        && crossing.compareTo(BigInteger.valueOf(overlapMax)) <= 0) {
                    isolateColumn(crossing.longValue(), min, max, cuts);
                }
            }
        }
    }

    private static void isolateColumn(long x, long min, long max, SortedSet<Long> cuts) {
        if (x >= min && x <= max) {
            cuts.add(x);
            cuts.add(x + 1);
        }
    }

    private static List<Span> slice(List<Edge> edges, final long x, boolean singleColumn) {
        List<Line> crossings = new ArrayList<Line>();
        List<Span> spans = new ArrayList<Span>();
        for (Edge edge : edges) {
            if (x < edge.start || x > edge.end) {
                continue;
            }
            if (edge.line != null && x < edge.end) {
                crossings.add(edge.line);
            }
            if (singleColumn) {
                // Include ties at the closed endpoints and edges lying along this column.
                spans.add(edge.line == null
                        ? new Span(new Line(Math.min(edge.startY, edge.endY)),
                            new Line(Math.max(edge.startY, edge.endY)))
                        : new Span(edge.line, edge.line));
            }
        }
        Collections.sort(crossings, new Comparator<Line>() {
            @Override
            public int compare(Line a, Line b) {
                return a.compareAt(b, x);
            }
        });
        for (int i = 1; i < crossings.size(); i += 2) {
            spans.add(new Span(crossings.get(i - 1), crossings.get(i)));
        }
        return spans;
    }

    private static boolean hasSharedBlock(Span a, Span b, long start, long end) {
        Line low = a.low.compareAt(b.low, start) >= 0 ? a.low : b.low;
        Line high = a.high.compareAt(b.high, start) <= 0 ? a.high : b.high;
        if (low.compareAt(high, start) > 0) {
            return false;
        }
        if (start == end) {
            return floorDivide(high.at(start), high.denominator)
                    .add(floorDivide(low.at(start).negate(), low.denominator)).signum() >= 0;
        }

        return count(low, high, start, end).signum() > 0;
    }

    private static BigInteger count(Line low, Line high, long start, long end) {
        // Between cuts, edge order is fixed. Count all lattice positions by
        // summing floor(high) - ceil(low) + 1 without stepping through each block.
        BigInteger columns = BigInteger.valueOf(end - start + 1);
        return columns.add(floorSum(columns, high.denominator, high.slope, high.at(start)))
                .add(floorSum(columns, low.denominator, low.slope.negate(), low.at(start).negate()));
    }

    private static BigInteger floorDivide(BigInteger numerator, BigInteger denominator) {
        BigInteger[] division = numerator.divideAndRemainder(denominator);
        return division[1].signum() < 0 ? division[0].subtract(ONE) : division[0];
    }

    /** Sum floor((a*i+b)/m) for 0 <= i < n by Euclidean reduction. */
    private static BigInteger floorSum(BigInteger n, BigInteger m, BigInteger a, BigInteger b) {
        BigInteger sum = ZERO;
        for (;;) {
            BigInteger aWhole = floorDivide(a, m);
            BigInteger bWhole = floorDivide(b, m);
            sum = sum.add(aWhole.multiply(n.multiply(n.subtract(ONE)).shiftRight(1)))
                    .add(bWhole.multiply(n));
            a = a.mod(m);
            b = b.mod(m);
            BigInteger height = a.multiply(n).add(b);
            if (height.compareTo(m) < 0) {
                return sum;
            }
            BigInteger[] next = height.divideAndRemainder(m);
            n = next[0];
            b = next[1];
            BigInteger previousM = m;
            m = a;
            a = previousM;
        }
    }

    private static final class Edge {
        private final long start;
        private final long startY;
        private final long end;
        private final long endY;
        private final Line line;

        private Edge(long start, long startY, long end, long endY) {
            this.start = start;
            this.startY = startY;
            this.end = end;
            this.endY = endY;
            this.line = start == end ? null : new Line(start, startY, end, endY);
        }
    }

    private static final class Line {
        private final BigInteger slope;
        private final BigInteger offset;
        private final BigInteger denominator;

        private Line(long y) {
            slope = ZERO;
            offset = BigInteger.valueOf(y);
            denominator = ONE;
        }

        private Line(long x1, long y1, long x2, long y2) {
            slope = BigInteger.valueOf(y2 - y1);
            denominator = BigInteger.valueOf(x2 - x1);
            offset = BigInteger.valueOf(y1).multiply(denominator).subtract(slope.multiply(BigInteger.valueOf(x1)));
        }

        private BigInteger at(long x) {
            return slope.multiply(BigInteger.valueOf(x)).add(offset);
        }

        private int compareAt(Line other, long x) {
            return at(x).multiply(other.denominator).compareTo(other.at(x).multiply(denominator));
        }
    }

    private static final class Span {
        private final Line low;
        private final Line high;

        private Span(Line low, Line high) {
            this.low = low;
            this.high = high;
        }
    }
}
