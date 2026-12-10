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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.UUID;

/** Places automatic bids in max-bid and registration-time priority order. */
public class AutoBidEngine {

    private static final Comparator<AutoBidConfig> CONFIG_PRIORITY =
            Comparator.comparingDouble(AutoBidConfig::getMaxBid)
                    .reversed()
                    .thenComparing(AutoBidConfig::getRegisteredAt)
                    .thenComparing(config -> config.getBidder().getUserId(),
                            Comparator.nullsLast(String::compareTo));

    /** Applies automatic bids until no configured bidder can exceed the current price. */
    public int processAuction(Auction auction) {
        if (auction == null || auction.getStatus() != AuctionStatus.RUNNING) {
            return 0;
        }

        PriorityQueue<AutoBidConfig> priorityQueue =
                new PriorityQueue<>(CONFIG_PRIORITY);
        priorityQueue.addAll(auction.getAutoBidConfigs());
        List<AutoBidConfig> configs = new ArrayList<>(priorityQueue);
        int automaticBidCount = 0;

        while (auction.getStatus() == AuctionStatus.RUNNING) {
            Bid currentBid = getCurrentBid(auction);
            AutoBidConfig config = findNextConfig(auction, currentBid, configs);
            if (config == null) {
                break;
            }

            double currentPrice = auction.getCurrentPrice();
            double nextAmount = calculateNextAmount(config, currentPrice, configs);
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
            List<AutoBidConfig> configs) {
        PriorityQueue<AutoBidConfig> priorityQueue = new PriorityQueue<>(CONFIG_PRIORITY);
        priorityQueue.addAll(configs);

        while (!priorityQueue.isEmpty()) {
            AutoBidConfig config = priorityQueue.remove();
            Bidder bidder = config.getBidder();
            if (!bidder.isActive() || auction.isSeller(bidder)
                    || isCurrentLeader(currentBid, bidder)
                    || config.getMaxBid() <= auction.getCurrentPrice()
                    || hasEarlierEqualLimit(config, configs)) {
                continue;
            }
            return config;
        }
        return null;
    }

    private double calculateNextAmount(AutoBidConfig config, double currentPrice,
            List<AutoBidConfig> configs) {
        double nextAmount = currentPrice + config.getIncrement();
        double nextCompetingLimit = configs.stream()
                .filter(other -> other != config
                        && other.getMaxBid() < config.getMaxBid()
                        && other.getBidder().isActive())
                .mapToDouble(AutoBidConfig::getMaxBid)
                .max()
                .orElse(currentPrice);
        if (nextCompetingLimit > currentPrice) {
            nextAmount = Math.max(nextAmount, nextCompetingLimit + config.getIncrement());
        }
        return Math.min(nextAmount, config.getMaxBid());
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

    private boolean hasEarlierEqualLimit(AutoBidConfig config, List<AutoBidConfig> configs) {
        return configs.stream().anyMatch(other -> other != config
                && Double.compare(other.getMaxBid(), config.getMaxBid()) == 0
                && (other.getRegisteredAt().isBefore(config.getRegisteredAt())
                || (other.getRegisteredAt().equals(config.getRegisteredAt())
                && compareBidderIds(other, config) < 0)));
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
