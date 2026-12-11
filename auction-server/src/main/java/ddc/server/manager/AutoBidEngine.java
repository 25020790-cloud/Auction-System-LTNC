package ddc.server.manager;

import ddc.server.exception.AuctionClosedException;
import ddc.server.exception.InvalidBidException;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.AutoBidConfig;
import ddc.server.model.Bid;
import ddc.server.model.user.Bidder;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

/** Places automatic bids in max-bid and registration-time priority order. */
public class AutoBidEngine {

    /** Applies automatic bids until no configured bidder can exceed the current price. */
    public int processAuction(Auction auction) {
        return processAuction(auction, Bidder::getBalance);
    }

    /** Applies automatic bids using funds left after commitments in other auctions. */
    public int processAuction(Auction auction, ToDoubleFunction<Bidder> availableFunds) {
        if (auction == null || auction.getStatus() != AuctionStatus.RUNNING) {
            return 0;
        }

        List<AutoBidConfig> configs = auction.getAutoBidConfigs();
        int automaticBidCount = 0;

        while (auction.getStatus() == AuctionStatus.RUNNING) {
            Bid currentBid = getCurrentBid(auction);
            AutoBidConfig config = findNextConfig(auction, currentBid, configs, availableFunds);
            if (config == null) {
                break;
            }

            double currentPrice = auction.getCurrentPrice();
            double nextAmount = calculateNextAmount(config, currentPrice, configs,
                    availableFunds.applyAsDouble(config.getBidder()), availableFunds);
            if (nextAmount <= currentPrice) {
                break;
            }

            long timestamp = System.currentTimeMillis();
            Bid automaticBid = new Bid(UUID.randomUUID().toString(), config.getBidder(),
                    nextAmount, timestamp);
            try {
                auction.placeBid(automaticBid);
            } catch (InvalidBidException | AuctionClosedException exception) {
                break;
            }
            LocalDateTime bidTime = LocalDateTime.ofInstant(
                    Instant.ofEpochMilli(timestamp), ZoneId.systemDefault());
            if (auction.extendEndTimeIfNeeded(bidTime)) {
                auction.notifyObservers(auction, automaticBid);
            }
            automaticBidCount++;
        }

        return automaticBidCount;
    }

    private AutoBidConfig findNextConfig(Auction auction, Bid currentBid,
            List<AutoBidConfig> configs, ToDoubleFunction<Bidder> availableFunds) {
        PriorityQueue<AutoBidConfig> priorityQueue = new PriorityQueue<>(
                Comparator.comparingDouble((AutoBidConfig config) -> effectiveLimit(config, availableFunds))
                        .reversed()
                        .thenComparing(AutoBidConfig::getRegisteredAt)
                        .thenComparing(config -> config.getBidder().getUserId(),
                                Comparator.nullsLast(String::compareTo)));
        priorityQueue.addAll(configs);

        while (!priorityQueue.isEmpty()) {
            AutoBidConfig config = priorityQueue.remove();
            Bidder bidder = config.getBidder();
            if (!bidder.isActive() || auction.isSeller(bidder)
                    || isCurrentLeader(currentBid, bidder)
                    || effectiveLimit(config, availableFunds) <= auction.getCurrentPrice()
                    || hasEarlierEqualLimit(config, configs, availableFunds)) {
                continue;
            }
            return config;
        }
        return null;
    }

    private double calculateNextAmount(AutoBidConfig config, double currentPrice,
            List<AutoBidConfig> configs, double availableFunds,
            ToDoubleFunction<Bidder> availableFundsForBidder) {
        double nextAmount = currentPrice + config.getIncrement();
        double nextCompetingLimit = configs.stream()
                .filter(other -> other != config
                        && effectiveLimit(other, availableFundsForBidder)
                                < effectiveLimit(config, availableFundsForBidder)
                        && other.getBidder().isActive())
                .mapToDouble(other -> effectiveLimit(other, availableFundsForBidder))
                .max()
                .orElse(currentPrice);
        if (nextCompetingLimit > currentPrice) {
            nextAmount = Math.max(nextAmount, nextCompetingLimit + config.getIncrement());
        }
        double effectiveLimit = Math.min(config.getMaxBid(), Math.max(0, availableFunds));
        return Math.min(nextAmount, effectiveLimit);
    }

    private Bid getCurrentBid(Auction auction) {
        List<Bid> history = auction.getBidHistory();
        return history.isEmpty() ? null : history.get(history.size() - 1);
    }

    private boolean isCurrentLeader(Bid currentBid, Bidder bidder) {
        if (currentBid == null || currentBid.getBidder() == null) {
            return false;
        }
        String currentBidderId = currentBid.getBidder().getUserId();
        String configuredBidderId = bidder.getUserId();
        return currentBidderId != null && currentBidderId.equals(configuredBidderId);
    }

    private boolean hasEarlierEqualLimit(AutoBidConfig config, List<AutoBidConfig> configs,
            ToDoubleFunction<Bidder> availableFunds) {
        return configs.stream().anyMatch(other -> other != config
                && Double.compare(effectiveLimit(other, availableFunds),
                        effectiveLimit(config, availableFunds)) == 0
                && (other.getRegisteredAt().isBefore(config.getRegisteredAt())
                || (other.getRegisteredAt().equals(config.getRegisteredAt())
                && compareBidderIds(other, config) < 0)));
    }

    private double effectiveLimit(AutoBidConfig config, ToDoubleFunction<Bidder> availableFunds) {
        return Math.min(config.getMaxBid(), Math.max(0, availableFunds.applyAsDouble(config.getBidder())));
    }

    private int compareBidderIds(AutoBidConfig first, AutoBidConfig second) {
        String firstId = first.getBidder().getUserId();
        String secondId = second.getBidder().getUserId();
        if (firstId == null) {
            return secondId == null ? 0 : 1;
        }
        return secondId == null ? -1 : firstId.compareTo(secondId);
    }
}
