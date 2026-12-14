/*
 * WorldGuard, a suite of tools for Minecraft
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldGuard team and contributors
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by the
 * Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package com.sk89q.worldguard.protection.managers.index;

import com.google.common.base.Predicate;
import com.google.common.base.Supplier;
import com.google.common.util.concurrent.ListeningExecutorService;
import com.google.common.util.concurrent.MoreExecutors;
import com.sk89q.worldguard.util.concurrent.EvenMoreExecutors;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.Vector2D;
import com.sk89q.worldguard.protection.managers.RegionDifference;
import com.sk89q.worldguard.protection.managers.RemovalStrategy;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.util.RegionCollectionConsumer;
import com.sk89q.worldguard.util.collect.LongHashTable;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Maintains a hash table for each chunk containing a list of regions that
 * are contained within that chunk, allowing for fast spatial lookup.
 */
public class ChunkHashTable implements ConcurrentRegionIndex {

    private ListeningExecutorService executor = createExecutor();
    private LongHashTable<ChunkState> states = new LongHashTable<ChunkState>();
    private final RegionIndex index;
    private final Object lock = new Object();
    private boolean closed;
    private long boundsRevision = ProtectedRegion.getBoundsRevision();

    /**
     * Create a new instance.
     *
     * @param index the index
     */
    public ChunkHashTable(RegionIndex index) {
        checkNotNull(index);
        this.index = index;
    }

    /**
     * Create an executor.
     *
     * @return an executor service
     */
    private ListeningExecutorService createExecutor() {
        return MoreExecutors.listeningDecorator(
                EvenMoreExecutors.newBoundedCachedThreadPool(0, 4, Integer.MAX_VALUE));
    }

    /**
     * Clear the current hash table and rebuild it in the background. The
     * caller holds the cache lock across the index change and invalidation.
     */
    private void rebuild() {
        boundsRevision = ProtectedRegion.getBoundsRevision();
        if (closed) {
            return;
        }

        LongHashTable<ChunkState> previousStates = states;
        executor.shutdownNow();
        states = new LongHashTable<ChunkState>();
        executor = createExecutor();

        List<ChunkState> rebuiltStates = new ArrayList<ChunkState>();
        for (ChunkState oldState : previousStates.values()) {
            Vector2D position = oldState.position;
            ChunkState state = new ChunkState(position);
            rebuiltStates.add(state);
            states.put(position.getBlockX(), position.getBlockZ(), state);
        }

        if (!rebuiltStates.isEmpty()) {
            executor.submit(new EnumerateRegions(rebuiltStates));
        }
    }

    private void refreshBounds() {
        if (boundsRevision != ProtectedRegion.getBoundsRevision()) {
            rebuild();
        }
    }

    /**
     * Waits until all currently executing background tasks complete.
     *
     * @param timeout the maximum time to wait
     * @param unit the time unit of the timeout argument
     * @return {@code true} if this executor terminated and
     *         {@code false} if the timeout elapsed before termination
     * @throws InterruptedException on interruption
     */
    public boolean awaitCompletion(long timeout, TimeUnit unit) throws InterruptedException {
        ListeningExecutorService previousExecutor;
        synchronized (lock) {
            previousExecutor = executor;
            if (!closed) {
                executor = createExecutor();
            }
        }
        previousExecutor.shutdown();
        return previousExecutor.awaitTermination(timeout, unit);
    }

    @Override
    public void bias(Vector2D chunkPosition) {
        checkNotNull(chunkPosition);
        synchronized (lock) {
            refreshBounds();
            int x = chunkPosition.getBlockX();
            int z = chunkPosition.getBlockZ();
            if (!closed && states.get(x, z) == null) {
                ChunkState state = new ChunkState(new Vector2D(x, z));
                states.put(x, z, state);
                executor.submit(new EnumerateRegions(Collections.singletonList(state)));
            }
        }
    }

    @Override
    public void biasAll(Collection<Vector2D> chunkPositions) {
        synchronized (lock) {
            for (Vector2D position : chunkPositions) {
                bias(position);
            }
        }
    }

    @Override
    public void forget(Vector2D chunkPosition) {
        checkNotNull(chunkPosition);
        synchronized (lock) {
            states.remove(chunkPosition.getBlockX(), chunkPosition.getBlockZ());
        }
    }

    @Override
    public void forgetAll() {
        synchronized (lock) {
            executor.shutdownNow();
            boundsRevision = ProtectedRegion.getBoundsRevision();
            states = new LongHashTable<ChunkState>();
            if (!closed) {
                executor = createExecutor();
            }
        }
    }

    /**
     * Stop cache work for a retired index. Any callers retaining the index can
     * still query the underlying region tree directly.
     */
    public void close() {
        synchronized (lock) {
            closed = true;
            forgetAll();
        }
    }

    @Override
    public void add(ProtectedRegion region) {
        synchronized (lock) {
            index.add(region);
            rebuild();
        }
    }

    @Override
    public void addAll(Collection<ProtectedRegion> regions) {
        synchronized (lock) {
            index.addAll(regions);
            rebuild();
        }
    }

    @Override
    public Set<ProtectedRegion> remove(String id, RemovalStrategy strategy) {
        synchronized (lock) {
            Set<ProtectedRegion> removed = index.remove(id, strategy);
            if (!removed.isEmpty()) {
                rebuild();
            }
            return removed;
        }
    }

    public Set<ProtectedRegion> removeApprovedTree(String id, Set<ProtectedRegion> approved) {
        if (!(index instanceof HashMapIndex)) {
            return Collections.emptySet();
        }
        synchronized (lock) {
            Set<ProtectedRegion> removed = ((HashMapIndex) index).removeApprovedTree(id, approved);
            if (!removed.isEmpty()) {
                rebuild();
            }
            return removed;
        }
    }

    @Override
    public boolean contains(String id) {
        return index.contains(id);
    }

    @Nullable
    @Override
    public ProtectedRegion get(String id) {
        return index.get(id);
    }

    @Override
    public void apply(Predicate<ProtectedRegion> consumer) {
        index.apply(consumer);
    }

    @Override
    public void applyContaining(Vector position, Predicate<ProtectedRegion> consumer) {
        checkNotNull(position);
        checkNotNull(consumer);

        Vector block = position.floor();
        List<ProtectedRegion> regions;
        synchronized (lock) {
            refreshBounds();
            ChunkState state = states.get(block.getBlockX() >> 4, block.getBlockZ() >> 4);
            regions = state == null ? null : state.regions;
        }

        if (regions != null) {
            for (ProtectedRegion region : regions) {
                if (region.contains(block) && !consumer.apply(region)) {
                    break;
                }
            }
        } else {
            index.applyContaining(block, consumer);
        }
    }

    @Override
    public void applyIntersecting(ProtectedRegion region, Predicate<ProtectedRegion> consumer) {
        index.applyIntersecting(region, consumer);
    }

    @Override
    public int size() {
        return index.size();
    }

    @Override
    public RegionDifference getAndClearDifference() {
        return index.getAndClearDifference();
    }

    @Override
    public void setDirty(RegionDifference difference) {
        index.setDirty(difference);
    }

    @Override
    public Collection<ProtectedRegion> values() {
        return index.values();
    }

    @Override
    public boolean isDirty() {
        return index.isDirty();
    }

    @Override
    public void setDirty(boolean dirty) {
        index.setDirty(dirty);
    }

    /**
     * A task to enumerate the regions for a list of provided chunks.
     */
    private class EnumerateRegions implements Runnable {
        private final List<ChunkState> chunks;

        private EnumerateRegions(List<ChunkState> chunks) {
            this.chunks = chunks;
        }

        @Override
        public void run() {
            for (ChunkState chunk : chunks) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                List<ProtectedRegion> regions = new ArrayList<ProtectedRegion>();
                Vector2D corner = chunk.position.multiply(16);
                ProtectedRegion chunkRegion = new ProtectedCuboidRegion(
                        "_",
                        corner.toVector(Integer.MIN_VALUE).toBlockVector(),
                        corner.add(15, 15).toVector(Integer.MAX_VALUE).toBlockVector());
                index.applyIntersecting(chunkRegion, new RegionCollectionConsumer(regions, false));
                Collections.sort(regions);
                chunk.regions = Collections.unmodifiableList(regions);
            }
        }
    }

    /**
     * Stores a cache of region data for a chunk.
     */
    private static class ChunkState {
        private final Vector2D position;
        @Nullable
        private volatile List<ProtectedRegion> regions;

        private ChunkState(Vector2D position) {
            this.position = position;
        }
    }

    /**
     * A factory for instances of {@code ChunkHashCache}.
     */
    public static class Factory implements Supplier<ChunkHashTable> {
        private final Supplier<? extends ConcurrentRegionIndex> supplier;

        public Factory(Supplier<? extends ConcurrentRegionIndex> supplier) {
            checkNotNull(supplier);
            this.supplier = supplier;
        }

        @Override
        public ChunkHashTable get() {
            return new ChunkHashTable(supplier.get());
        }
    }

}
