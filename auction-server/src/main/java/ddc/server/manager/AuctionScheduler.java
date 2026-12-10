package ddc.server.manager;

import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Periodically advances auction states and persists completed transitions. */
public final class AuctionScheduler {
    private static final long CHECK_INTERVAL_SECONDS = 1L;

    private final AuctionManager auctionManager;
    private ScheduledExecutorService executor;
    private boolean running;

    public AuctionScheduler(AuctionManager auctionManager) {
        this.auctionManager = Objects.requireNonNull(auctionManager, "auctionManager cannot be null");
    }

    public synchronized void start() {
        if (running) {
            return;
        }

        running = true;
        executor = newExecutor();
        executor.scheduleWithFixedDelay(
                this::safeCheckStatuses,
                0L,
                CHECK_INTERVAL_SECONDS,
                TimeUnit.SECONDS);
    }

    public synchronized void stop() {
        if (!running) {
            return;
        }

        running = false;
        ScheduledExecutorService currentExecutor = executor;
        executor = null;
        if (currentExecutor != null) {
            currentExecutor.shutdown();
            try {
                if (!currentExecutor.awaitTermination(3, TimeUnit.SECONDS)) {
                    currentExecutor.shutdownNow();
                    currentExecutor.awaitTermination(2, TimeUnit.SECONDS);
                }
            } catch (InterruptedException e) {
                currentExecutor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    public synchronized boolean isRunning() {
        return running;
    }

    private void safeCheckStatuses() {
        try {
            // AuctionManager xử lý cả chuyển trạng thái theo giờ và hủy phiên hết hạn không có bid.
            auctionManager.checkAuctionStatuses();
        } catch (RuntimeException exception) {
            // Keep the scheduler alive if persistence or one auction fails.
            System.err.println("Auction scheduler task failed: " + exception.getMessage());
        }
    }

    private ScheduledExecutorService newExecutor() {
        return Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "Auction-Scheduler");
            thread.setDaemon(true);
            return thread;
        });
    }
}
