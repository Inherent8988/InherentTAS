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
 * Dijkstra path search over "feet positions".
 * A node is a block position where the player's feet are, with a solid floor below.
 * Moves: walk, jump up one block, drop up to 3 blocks, and digging through blocks
 * (dig-stairs down, dig-stairs up, tunnels). Never walks into liquids, never digs next to lava.
 */
public final class Pathfinder {
    private Pathfinder() {}

    public static final class Node {
        public final BlockPos pos;
        public final Node parent;
        public final double cost;
        /** Blocks that must be removed before the player can enter this node. */
        public final List<BlockPos> breaks;

        Node(BlockPos pos, Node parent, double cost, List<BlockPos> breaks) {
            this.pos = pos;
            this.parent = parent;
            this.cost = cost;
            this.breaks = breaks;
        }
    }

    public static List<Node> find(World w, BlockPos start, Predicate<BlockPos> goal, int maxNodes) {
        PriorityQueue<Node> open = new PriorityQueue<>(64, new Comparator<Node>() {
            @Override
            public int compare(Node a, Node b) {
                return Double.compare(a.cost, b.cost);
            }
        });
        Map<Long, Double> best = new HashMap<>();
        Node first = new Node(start, null, 0, new ArrayList<BlockPos>());
        open.add(first);
        best.put(start.toLong(), 0.0);
        int expanded = 0;

        while (!open.isEmpty() && expanded < maxNodes) {
            Node n = open.poll();
            Double b = best.get(n.pos.toLong());
            if (b != null && n.cost > b + 1e-9) continue;
            if (goal.test(n.pos)) return build(n);
            expanded++;
            expand(w, n, open, best);
        }
        return null;
    }

    private static List<Node> build(Node end) {
        List<Node> path = new ArrayList<>();
        for (Node n = end; n != null; n = n.parent) path.add(n);
        Collections.reverse(path);
        return path;
    }

    private static void add(PriorityQueue<Node> open, Map<Long, Double> best, Node parent,
                            BlockPos pos, double cost, List<BlockPos> breaks) {
        double total = parent.cost + cost;
        Double old = best.get(pos.toLong());
        if (old != null && old <= total) return;
        best.put(pos.toLong(), total);
        open.add(new Node(pos, parent, total, breaks));
    }

    private static void expand(World w, Node n, PriorityQueue<Node> open, Map<Long, Double> best) {
        for (EnumFacing f : EnumFacing.HORIZONTALS) {
            BlockPos a = n.pos.offset(f);
            if (!loaded(w, a)) continue;

            List<BlockPos> br = new ArrayList<>();
            double c = clear(w, a, br);
            if (c >= 0) {
                if (solidFloor(w, a.down())) {
                    // plain walk (possibly digging a tunnel)
                    add(open, best, n, a, 1 + c, br);

                    // dig-stairs down: remove the floor and step into the hole
                    BlockPos hole = a.down();
                    if (breakable(w, hole) && solidFloor(w, hole.down()) && loaded(w, hole.down())) {
                        List<BlockPos> br2 = new ArrayList<>(br);
                        br2.add(hole);
                        add(open, best, n, hole, 1 + c + breakCost(w, hole) + 2.5, br2);
                    }
                } else {
                    // drop down up to 3 blocks
                    List<BlockPos> brk = new ArrayList<>(br);
                    double cost = 1 + c;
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
                            add(open, best, n, cell, cost, new ArrayList<>(brk));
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
                            add(open, best, n, up, 2 + c3 + cc, br3);
                        }
                    }
                }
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
