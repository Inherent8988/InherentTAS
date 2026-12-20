package com.inherent.tas.bot;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Predicate;

/**
 * Path search over "feet positions" (a node = block where the feet are, with a solid floor below).
 * Moves: walk, jump up one block, drop up to 3 blocks, dig tunnels / stairs, and (in dig mode)
 * dig a straight shaft down. Never walks into liquids and never digs next to lava.
 * With a hint position it runs a weighted A* (fast, not always the cheapest path).
 */
public final class Pathfinder {
    private Pathfinder() {}

    public static final class Node {
        public final BlockPos pos;
        public final Node parent;
        public final double cost;
        final double f;
        /** Blocks that must be removed before the player can enter this node. */
        public final List<BlockPos> breaks;

        Node(BlockPos pos, Node parent, double cost, double f, List<BlockPos> breaks) {
            this.pos = pos;
            this.parent = parent;
            this.cost = cost;
            this.f = f;
            this.breaks = breaks;
        }
    }

    private static final class Ctx {
        BlockPos hint;
        double weight;
        boolean shaft;
        PriorityQueue<Node> open;
        Map<Long, Double> best = new HashMap<>();

        double h(BlockPos p) {
            if (hint == null) return 0;
            double dx = p.getX() - hint.getX();
            double dz = p.getZ() - hint.getZ();
            double dy = Math.abs(p.getY() - hint.getY());
            return weight * (Math.sqrt(dx * dx + dz * dz) + 1.5 * dy);
        }
    }

    public static List<Node> find(World w, BlockPos start, Predicate<BlockPos> goal, int maxNodes) {
        return find(w, start, goal, maxNodes, null, 0, false);
    }

    public static List<Node> find(World w, BlockPos start, Predicate<BlockPos> goal, int maxNodes,
                                  BlockPos hint, double hintWeight, boolean shaft) {
        final Ctx c = new Ctx();
        c.hint = hint;
        c.weight = hintWeight;
        c.shaft = shaft;
        c.open = new PriorityQueue<>(64, new Comparator<Node>() {
            @Override
            public int compare(Node a, Node b) {
                return Double.compare(a.f, b.f);
            }
        });
        Node first = new Node(start, null, 0, c.h(start), new ArrayList<BlockPos>());
        c.open.add(first);
        c.best.put(start.toLong(), 0.0);
        int expanded = 0;

        while (!c.open.isEmpty() && expanded < maxNodes) {
            Node n = c.open.poll();
            Double b = c.best.get(n.pos.toLong());
            if (b != null && n.cost > b + 1e-9) continue;
            if (goal.test(n.pos)) return build(n);
            expanded++;
            expand(w, n, c);
        }
        return null;
    }

    private static List<Node> build(Node end) {
        List<Node> path = new ArrayList<>();
        for (Node n = end; n != null; n = n.parent) path.add(n);
        Collections.reverse(path);
        return path;
    }

    private static void add(Ctx c, Node parent, BlockPos pos, double cost, List<BlockPos> breaks) {
        double total = parent.cost + cost;
        Double old = c.best.get(pos.toLong());
        if (old != null && old <= total) return;
        c.best.put(pos.toLong(), total);
        c.open.add(new Node(pos, parent, total, total + c.h(pos), breaks));
    }

    private static void expand(World w, Node n, Ctx c) {
        for (EnumFacing f : EnumFacing.HORIZONTALS) {
            BlockPos a = n.pos.offset(f);
            if (!loaded(w, a)) continue;

            List<BlockPos> br = new ArrayList<>();
            double cl = clear(w, a, br);
            if (cl >= 0) {
                if (solidFloor(w, a.down())) {
                    // plain walk (possibly digging a tunnel)
                    add(c, n, a, 1 + cl, br);

                    // dig-stairs down: remove the floor and step into the hole
                    BlockPos hole = a.down();
                    if (breakable(w, hole) && loaded(w, hole.down()) && solidFloor(w, hole.down())) {
                        List<BlockPos> br2 = new ArrayList<>(br);
                        br2.add(hole);
                        add(c, n, hole, 1 + cl + breakCost(w, hole) + 2.5, br2);
                    }
                } else {
                    // drop down up to 3 blocks
                    List<BlockPos> brk = new ArrayList<>(br);
                    double cost = 1 + cl;
                    for (int k = 1; k <= 3; k++) {
                        BlockPos cell = a.down(k);
                        if (!loaded(w, cell)) break;
                        if (!passable(w, cell)) {
                            if (k == 1 && breakable(w, cell)) {
                                brk.add(cell);
                                cost += breakCost(w, cell);
                            } else {
                                break;
                            }
                        }
                        cost += 1.2;
                        if (solidFloor(w, cell.down())) {
                            add(c, n, cell, cost, new ArrayList<>(brk));
                            break;
                        }
                    }
                }
            }

            // jump up one block (possibly digging out the space)
            if (solidFloor(w, a)) {
                BlockPos head2 = n.pos.up(2);
                List<BlockPos> br3 = new ArrayList<>();
                double c3 = 0;
                boolean ok = true;
                if (!passable(w, head2)) {
                    if (breakable(w, head2)) {
                        br3.add(head2);
                        c3 += breakCost(w, head2);
                    } else {
                        ok = false;
                    }
                }
                if (ok) {
                    BlockPos up = a.up();
                    if (loaded(w, up.up())) {
                        double cc = clear(w, up, br3);
                        if (cc >= 0) {
                            add(c, n, up, 2 + c3 + cc, br3);
                        }
                    }
                }
            }
        }

        // dig mode: straight shaft down (cannot be climbed back, used to reach a place below)
        if (c.shaft) {
            BlockPos d = n.pos.down();
            if (loaded(w, d) && loaded(w, d.down()) && breakable(w, d) && solidFloor(w, d.down())) {
                List<BlockPos> brs = new ArrayList<>();
                brs.add(d);
                add(c, n, d, 2.5 + breakCost(w, d), brs);
            }
        }
    }

    /** Cost to clear feet+head cells of a standing position; appends blocks to break. -1 if impossible. */
    private static double clear(World w, BlockPos feet, List<BlockPos> breaks) {
        double c = 0;
        for (int i = 1; i >= 0; i--) {
            BlockPos p = feet.up(i);
            if (!loaded(w, p)) return -1;
            if (passable(w, p)) continue;
            if (!breakable(w, p)) return -1;
            breaks.add(p);
            c += breakCost(w, p);
        }
        return c;
    }

    public static boolean loaded(World w, BlockPos p) {
        return p.getY() >= 1 && p.getY() < 254 && w.isBlockLoaded(p);
    }

    public static boolean passable(World w, BlockPos p) {
        IBlockState s = w.getBlockState(p);
        Block b = s.getBlock();
        if (s.getMaterial().isLiquid()) return false;
        if (b == Blocks.FIRE || b == Blocks.WEB) return false;
        return s.getCollisionBoundingBox(w, p) == null;
    }

    public static boolean breakable(World w, BlockPos p) {
        IBlockState s = w.getBlockState(p);
        Material m = s.getMaterial();
        if (m == Material.AIR || m.isLiquid()) return false;
        if (s.getBlockHardness(w, p) < 0) return false;
        for (EnumFacing f : EnumFacing.values()) {
            if (w.getBlockState(p.offset(f)).getMaterial() == Material.LAVA) return false;
        }
        return true;
    }

    public static double breakCost(World w, BlockPos p) {
        float h = w.getBlockState(p).getBlockHardness(w, p);
        return 2 + Math.max(0f, h) * 4;
    }

    public static boolean solidFloor(World w, BlockPos p) {
        IBlockState s = w.getBlockState(p);
        Block b = s.getBlock();
        if (s.getMaterial().isLiquid()) return false;
        if (b == Blocks.CACTUS || b == Blocks.MAGMA || b == Blocks.FIRE) return false;
        return s.getMaterial().blocksMovement() && s.isFullCube();
    }
}
