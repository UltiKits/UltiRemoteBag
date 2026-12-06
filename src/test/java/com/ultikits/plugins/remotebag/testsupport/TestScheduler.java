package com.ultikits.plugins.remotebag.testsupport;

import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskContext;
import com.ultikits.ultitools.scheduling.TaskHandle;
import com.ultikits.ultitools.scheduling.TaskState;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A test {@link Scheduler} that runs every task inline (immediately, on the calling thread) and
 * records what was asked: delays of {@code runLater} calls and repeating-task parameters. 6.x
 * tests captured {@code Bukkit.getScheduler()} tasks the same way (MockBukkit's scheduler or the
 * deferred-commands list); this is the 7.x {@code Scheduler} equivalent.
 */
public final class TestScheduler implements Scheduler {

    /** Delays of every {@code runLater} seen, in call order. */
    public final List<Duration> laterDelays = new ArrayList<>();

    /** Parameters of every {@code runRepeating} seen. */
    public final List<Duration[]> repeating = new ArrayList<>();

    /**
     * When set, tasks submitted through {@link #entity} are handed here instead of running inline,
     * so a test can observe that a click only DEFERRED its work and run it by hand afterwards.
     */
    public java.util.function.Consumer<Runnable> entityOverride;

    private final TaskContext inline = new TaskContext() {
        @Override
        public TaskHandle run(Runnable task) {
            task.run();
            return done();
        }

        @Override
        public TaskHandle runLater(Duration delay, Runnable task) {
            laterDelays.add(delay);
            task.run();
            return done();
        }

        @Override
        public TaskHandle runRepeating(Duration delay, Duration period,
                                       Consumer<? super TaskHandle> task) {
            repeating.add(new Duration[]{delay, period});
            task.accept(done());
            return done();
        }

        @Override
        public <T> CompletableFuture<T> supply(Supplier<? extends T> supplier) {
            return CompletableFuture.completedFuture(supplier.get());
        }

        @Override
        public boolean isCurrentThread() {
            return true;
        }

        @Override
        public void execute(Runnable task) {
            task.run();
        }
    };

    @Override
    public String owner() {
        return "ultiremotebag-test";
    }

    @Override
    public TaskContext global() {
        return inline;
    }

    @Override
    public TaskContext region(Location location) {
        return inline;
    }

    @Override
    public TaskContext region(World world, int chunkX, int chunkZ) {
        return inline;
    }

    @Override
    public TaskContext entity(Entity entity) {
        if (entityOverride == null) {
            return inline;
        }
        return new TaskContext() {
            @Override
            public TaskHandle run(Runnable task) {
                entityOverride.accept(task);
                return done();
            }

            @Override
            public TaskHandle runLater(Duration delay, Runnable task) {
                laterDelays.add(delay);
                entityOverride.accept(task);
                return done();
            }

            @Override
            public TaskHandle runRepeating(Duration delay, Duration period,
                                           Consumer<? super TaskHandle> task) {
                repeating.add(new Duration[]{delay, period});
                task.accept(done());
                return done();
            }

            @Override
            public <T> CompletableFuture<T> supply(Supplier<? extends T> supplier) {
                return CompletableFuture.completedFuture(supplier.get());
            }

            @Override
            public boolean isCurrentThread() {
                return true;
            }

            @Override
            public void execute(Runnable task) {
                entityOverride.accept(task);
            }
        };
    }

    @Override
    public TaskContext async() {
        return inline;
    }

    private static TaskHandle done() {
        return new TaskHandle() {
            @Override
            public TaskState state() {
                return TaskState.COMPLETED;
            }

            @Override
            public boolean isRepeating() {
                return false;
            }

            @Override
            public boolean cancel() {
                return false;
            }

            @Override
            public CompletionStage<Void> completion() {
                return CompletableFuture.completedFuture(null);
            }
        };
    }
}
