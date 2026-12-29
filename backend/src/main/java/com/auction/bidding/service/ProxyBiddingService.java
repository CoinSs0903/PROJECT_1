package com.auction.bidding.service;

import com.auction.auction.entity.Auction;
import com.auction.auction.entity.AuctionStatus;
import com.auction.auction.repository.AuctionRepository;
import com.auction.audit.facade.AuditLogFacade;
import com.auction.bidding.dto.BidResultDto;
import com.auction.bidding.entity.Bid;
import com.auction.bidding.entity.ProxyBid;
import com.auction.bidding.repository.BidRepository;
import com.auction.bidding.repository.ProxyBidRepository;
import com.auction.catalog.entity.Item;
import com.auction.catalog.repository.ItemRepository;
import com.auction.common.util.MoneyUtil;
import com.auction.common.util.StringUtil;
import com.auction.notification.facade.NotificationFacade;
import com.auction.realtime.service.AuctionRealtimeNotifier;
import com.auction.user.entity.User;
import com.auction.user.entity.UserStatus;
import com.auction.user.repository.UserRepository;
import com.auction.common.config.CacheInvalidator;
import com.auction.wallet.facade.WalletFacade;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class ProxyBiddingService {

    private final AuctionRepository auctionRepository;
    private final ProxyBidRepository proxyBidRepository;
    private final BidRepository bidRepository;
    private final ItemRepository itemRepository;
    private final UserRepository userRepository;
    private final NotificationFacade notificationFacade;
    private final AuditLogFacade auditLogFacade;
    private AuctionRealtimeNotifier realtimeNotifier;

    @Autowired(required = false)
    private WalletFacade walletFacade;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    private void freezeBidder(Long bidderId, long amount, Long auctionId) {
        if (walletFacade != null && amount > 0) {
            walletFacade.freezeFunds(bidderId, amount,
                    "BID_FREEZE_" + auctionId + "_" + bidderId + "_" + UUID.randomUUID());
        }
    }

    private void unfreezeBidder(Long bidderId, long amount, Long auctionId) {
        if (walletFacade != null && bidderId != null && amount > 0) {
            walletFacade.unfreezeFunds(bidderId, amount,
                    "BID_UNFREEZE_" + auctionId + "_" + bidderId + "_" + UUID.randomUUID());
        }
    }

    private void evictAuctionCaches() {
        if (cacheInvalidator != null) {
            cacheInvalidator.evictAuctionCaches();
        }
    }

    public ProxyBiddingService(
            AuctionRepository auctionRepository,
            ProxyBidRepository proxyBidRepository,
            BidRepository bidRepository,
            ItemRepository itemRepository,
            UserRepository userRepository,
            NotificationFacade notificationFacade,
            AuditLogFacade auditLogFacade) {
        this.auctionRepository = auctionRepository;
        this.proxyBidRepository = proxyBidRepository;
        this.bidRepository = bidRepository;
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
        this.notificationFacade = notificationFacade;
        this.auditLogFacade = auditLogFacade;
    }

    @Autowired(required = false)
    public void setRealtimeNotifier(AuctionRealtimeNotifier realtimeNotifier) {
        this.realtimeNotifier = realtimeNotifier;
    }

    private void notifyRealtime(Long auctionId, long price, int bidCount, String maskedUser, boolean reserveMet) {
        if (realtimeNotifier != null) {
            realtimeNotifier.broadcastBidUpdate(auctionId, price, bidCount, maskedUser, reserveMet);
        }
    }

    @Transactional
    public BidResultDto processBid(Long auctionId, Long bidderId, long maxAmount) {
        // 1. Khóa dòng người dùng trước (cùng thứ tự khóa với luồng Admin khóa tài khoản)
        // để trạng thái ACTIVE/RESTRICTED_BIDDING/BANNED không bị race với thao tác đặt giá.
        User bidder = userRepository.findByIdForUpdate(bidderId)
                .orElseThrow(() -> new IllegalArgumentException("Người dùng không tồn tại: " + bidderId));
        if (bidder.getStatus() == UserStatus.RESTRICTED_BIDDING) {
            throw new IllegalStateException("Tài khoản của bạn đang bị hạn chế đấu giá. Bạn không thể đặt thêm giá mới hoặc Mua Ngay.");
        }
        if (bidder.getStatus() != UserStatus.ACTIVE) {
            throw new IllegalStateException("Tài khoản của bạn đã bị khóa, không thể tham gia đấu giá.");
        }

        // 2. Pessimistic write lock on auction
        Auction auction = auctionRepository.findByIdForUpdate(auctionId)
                .orElseThrow(() -> new IllegalArgumentException("Phiên đấu giá không tồn tại: " + auctionId));

        // 3. Validate auction state
        if (auction.getStatus() != AuctionStatus.ACTIVE) {
            throw new IllegalStateException("Phiên đấu giá không ở trạng thái hoạt động (Trạng thái: " + auction.getStatus() + ").");
        }
        if (auction.getEndTime().isBefore(LocalDateTime.now())) {
            throw new IllegalStateException("Phiên đấu giá đã kết thúc.");
        }

        Item item = itemRepository.findById(auction.getItemId())
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy thông tin sản phẩm"));

        if (item.getSellerId().equals(bidderId)) {
            throw new IllegalArgumentException("Người bán không thể tự đặt giá cho sản phẩm của mình.");
        }

        // Validate minimum required bid
        long minBid = (auction.getBidCount() == 0)
                ? auction.getStartingPrice()
                : (auction.getCurrentPrice() + MoneyUtil.calculateBidIncrement(auction.getCurrentPrice()));

        if (maxAmount < minBid) {
            throw new IllegalArgumentException("Mức giá tối đa bạn đặt (" + MoneyUtil.formatVnd(maxAmount)
                    + ") phải lớn hơn hoặc bằng mức giá tối thiểu (" + MoneyUtil.formatVnd(minBid) + ").");
        }

        // 3. Find current top proxy bid
        Optional<ProxyBid> topProxyOpt = proxyBidRepository.findTopByAuctionIdOrderByMaxAmountDescCreatedAtAsc(auctionId);
        Optional<ProxyBid> bidderProxyOpt = proxyBidRepository.findByAuctionIdAndBidderId(auctionId, bidderId);

        // Case A: First bid on the auction
        if (topProxyOpt.isEmpty()) {
            // Khóa (đóng băng) toàn bộ mức giá trần của người đặt đầu tiên
            freezeBidder(bidderId, maxAmount, auctionId);
            ProxyBid newProxy = bidderProxyOpt.orElseGet(ProxyBid::new);
            newProxy.setAuctionId(auctionId);
            newProxy.setBidderId(bidderId);
            newProxy.setMaxAmount(maxAmount);
            proxyBidRepository.save(newProxy);

            long newPrice = auction.getStartingPrice();
            if (auction.getReservePrice() != null && maxAmount >= auction.getReservePrice()) {
                auction.setReserveMet(true);
                if (newPrice < auction.getReservePrice()) {
                    newPrice = auction.getReservePrice();
                }
            }

            auction.setCurrentPrice(newPrice);
            auction.setStepPrice(MoneyUtil.calculateBidIncrement(newPrice));
            auction.setHighestBidderId(bidderId);
            auction.setBidCount(auction.getBidCount() + 1);
            auctionRepository.save(auction);

            Bid bid = new Bid();
            bid.setAuctionId(auctionId);
            bid.setBidderId(bidderId);
            bid.setBidAmount(newPrice);
            bid.setAutoBid(false);
            bidRepository.save(bid);

            auditLogFacade.log("BID_PLACED", bidderId, "Auction", auctionId,
                    "Đặt giá đầu tiên: " + newPrice + ", giá tối đa: " + maxAmount);

            String maskedName = StringUtil.maskUsername(bidder.getUsername());
            notifyRealtime(auctionId, newPrice, auction.getBidCount(), maskedName, auction.isReserveMet());
            evictAuctionCaches();

            return BidResultDto.success("Đặt giá thành công! Bạn đang dẫn đầu phiên đấu giá.",
                    newPrice, auction.getBidCount(), maskedName,
                    auction.isReserveMet(), true);
        }

        ProxyBid topProxy = topProxyOpt.get();

        // Case B: Bidder is currently already the leader
        if (topProxy.getBidderId().equals(bidderId)) {
            if (maxAmount <= topProxy.getMaxAmount()) {
                throw new IllegalArgumentException("Mức giá tối đa mới (" + MoneyUtil.formatVnd(maxAmount)
                        + ") phải cao hơn mức giá tối đa hiện tại của bạn (" + MoneyUtil.formatVnd(topProxy.getMaxAmount()) + ").");
            }

            // Chỉ đóng băng thêm phần chênh lệch so với mức trần cũ
            freezeBidder(bidderId, maxAmount - topProxy.getMaxAmount(), auctionId);
            topProxy.setMaxAmount(maxAmount);
            proxyBidRepository.save(topProxy);

            if (auction.getReservePrice() != null && !auction.isReserveMet() && maxAmount >= auction.getReservePrice()) {
                auction.setReserveMet(true);
                if (auction.getCurrentPrice() < auction.getReservePrice()) {
                    auction.setCurrentPrice(auction.getReservePrice());
                    auction.setStepPrice(MoneyUtil.calculateBidIncrement(auction.getCurrentPrice()));
                    Bid autoBid = new Bid();
                    autoBid.setAuctionId(auctionId);
                    autoBid.setBidderId(bidderId);
                    autoBid.setBidAmount(auction.getCurrentPrice());
                    autoBid.setAutoBid(true);
                    bidRepository.save(autoBid);
                    auctionRepository.save(auction);
                }
            }

            auditLogFacade.log("BID_UPDATED", bidderId, "Auction", auctionId,
                    "Nâng mức giá tối đa lên " + maxAmount);

            String maskedName = StringUtil.maskUsername(bidder.getUsername());
            notifyRealtime(auctionId, auction.getCurrentPrice(), auction.getBidCount(), maskedName, auction.isReserveMet());
            evictAuctionCaches();

            return BidResultDto.success("Cập nhật mức giá tối đa thành công! Bạn tiếp tục dẫn đầu.",
                    auction.getCurrentPrice(), auction.getBidCount(), maskedName,
                    auction.isReserveMet(), true);
        }

        // Case C: New bidder vs Existing leader
        long maxL = topProxy.getMaxAmount();
        Long leaderId = topProxy.getBidderId();

        if (maxAmount > maxL) {
            // New bidder beats the existing leader: đóng băng tiền người mới, hoàn tiền người cũ
            freezeBidder(bidderId, maxAmount, auctionId);
            unfreezeBidder(leaderId, maxL, auctionId);
            long newPrice = Math.min(maxAmount, maxL + MoneyUtil.calculateBidIncrement(maxL));
            if (auction.getReservePrice() != null && maxAmount >= auction.getReservePrice()) {
                auction.setReserveMet(true);
                if (newPrice < auction.getReservePrice()) {
                    newPrice = Math.min(maxAmount, auction.getReservePrice());
                }
            }

            ProxyBid newProxy = bidderProxyOpt.orElseGet(ProxyBid::new);
            newProxy.setAuctionId(auctionId);
            newProxy.setBidderId(bidderId);
            newProxy.setMaxAmount(maxAmount);
            proxyBidRepository.save(newProxy);

            auction.setCurrentPrice(newPrice);
            auction.setStepPrice(MoneyUtil.calculateBidIncrement(newPrice));
            auction.setHighestBidderId(bidderId);
            auction.setBidCount(auction.getBidCount() + 1);
            auctionRepository.save(auction);

            Bid bid = new Bid();
            bid.setAuctionId(auctionId);
            bid.setBidderId(bidderId);
            bid.setBidAmount(newPrice);
            bid.setAutoBid(false);
            bidRepository.save(bid);

            // Notify outbid leader
            notificationFacade.sendNotification(leaderId, "OUTBID", "Bạn đã bị vượt giá!",
                    "Có người vừa đặt giá cao hơn bạn trong phiên đấu giá #" + auctionId
                            + ". Giá hiện tại là " + MoneyUtil.formatVnd(newPrice) + ".",
                    "/auctions/" + auctionId);

            auditLogFacade.log("BID_PLACED", bidderId, "Auction", auctionId,
                    "Vượt người dẫn đầu. Giá mới: " + newPrice + ", giá tối đa: " + maxAmount);

            String maskedName = StringUtil.maskUsername(bidder.getUsername());
            notifyRealtime(auctionId, newPrice, auction.getBidCount(), maskedName, auction.isReserveMet());
            evictAuctionCaches();

            return BidResultDto.success("Đặt giá thành công! Bạn đang dẫn đầu phiên đấu giá.",
                    newPrice, auction.getBidCount(), maskedName,
                    auction.isReserveMet(), true);
        } else {
            // Existing leader wins automatically!
            // Vẫn kiểm tra đủ số dư của người đặt mới rồi hoàn lại ngay vì họ bị vượt tức thì
            freezeBidder(bidderId, maxAmount, auctionId);
            unfreezeBidder(bidderId, maxAmount, auctionId);
            long newPrice = Math.min(maxL, maxAmount + MoneyUtil.calculateBidIncrement(maxAmount));
            if (auction.getReservePrice() != null && maxL >= auction.getReservePrice()) {
                auction.setReserveMet(true);
                if (newPrice < auction.getReservePrice()) {
                    newPrice = Math.min(maxL, auction.getReservePrice());
                }
            }

            ProxyBid newProxy = bidderProxyOpt.orElseGet(ProxyBid::new);
            newProxy.setAuctionId(auctionId);
            newProxy.setBidderId(bidderId);
            newProxy.setMaxAmount(Math.max(newProxy.getMaxAmount(), maxAmount));
            proxyBidRepository.save(newProxy);

            // Record bidder B's bid without exposing their secret maxAmount (BR-07)
            Bid bidderBid = new Bid();
            bidderBid.setAuctionId(auctionId);
            bidderBid.setBidderId(bidderId);
            bidderBid.setBidAmount(minBid);
            bidderBid.setAutoBid(false);
            bidRepository.save(bidderBid);

            // Record leader's auto-outbid
            Bid autoBid = new Bid();
            autoBid.setAuctionId(auctionId);
            autoBid.setBidderId(leaderId);
            autoBid.setBidAmount(newPrice);
            autoBid.setAutoBid(true);
            bidRepository.save(autoBid);

            auction.setCurrentPrice(newPrice);
            auction.setStepPrice(MoneyUtil.calculateBidIncrement(newPrice));
            auction.setBidCount(auction.getBidCount() + 2);
            auctionRepository.save(auction);

            String leaderMasked = userRepository.findById(leaderId)
                    .map(u -> StringUtil.maskUsername(u.getUsername()))
                    .orElse("***");

            notifyRealtime(auctionId, newPrice, auction.getBidCount(), leaderMasked, auction.isReserveMet());
            evictAuctionCaches();

            // Notify bidder they are outbid immediately
            notificationFacade.sendNotification(bidderId, "OUTBID", "Giá của bạn đã bị vượt ngay lập tức!",
                    "Giá tối đa bạn đặt (" + MoneyUtil.formatVnd(maxAmount)
                            + ") đã bị hệ thống tự động của người dẫn đầu vượt qua. Giá hiện tại là "
                            + MoneyUtil.formatVnd(newPrice) + ".",
                    "/auctions/" + auctionId);

            auditLogFacade.log("BID_OUTBID", bidderId, "Auction", auctionId,
                    "Bị hệ thống tự động vượt ngay lập tức với giá " + newPrice);

            return BidResultDto.success("Giá đặt của bạn đã bị vượt qua ngay lập tức bởi giá tự động của người dẫn đầu.",
                    newPrice, auction.getBidCount(), leaderMasked,
                    auction.isReserveMet(), false);
        }
    }

    /**
     * Rút lại giá (Bid Retraction - Day 18 / BR-14)
     * Người mua chỉ được rút lại giá nếu còn hơn 12 tiếng trước khi phiên kết thúc
     */
    @Transactional
    public void retractBid(Long auctionId, Long bidderId, String reason) {
        Auction auction = auctionRepository.findByIdForUpdate(auctionId)
                .orElseThrow(() -> new IllegalArgumentException("Phiên đấu giá không tồn tại: " + auctionId));

        if (auction.getStatus() != AuctionStatus.ACTIVE) {
            throw new IllegalStateException("Chỉ có thể rút giá trong phiên đang hoạt động.");
        }

        LocalDateTime now = LocalDateTime.now();
        if (auction.getEndTime().isBefore(now.plusHours(12))) {
            throw new IllegalStateException("Không thể rút giá khi phiên đấu giá còn ít hơn 12 giờ (Quy tắc BR-14).");
        }

        ProxyBid bidderProxy = proxyBidRepository.findByAuctionIdAndBidderId(auctionId, bidderId)
                .orElseThrow(() -> new IllegalArgumentException("Bạn chưa từng đặt giá trong phiên này."));

        boolean bidderWasLeader = proxyBidRepository.findTopByAuctionIdOrderByMaxAmountDescCreatedAtAsc(auctionId)
                .map(p -> p.getBidderId().equals(bidderId))
                .orElse(false);
        long retractedMax = bidderProxy.getMaxAmount();

        proxyBidRepository.delete(bidderProxy);

        // Tính toán lại người dẫn đầu và mức giá hiện tại
        List<ProxyBid> remaining = proxyBidRepository.findByAuctionIdOrderByMaxAmountDesc(auctionId);
        if (bidderWasLeader) {
            // Hoàn tiền đóng băng của người vừa rút giá
            unfreezeBidder(bidderId, retractedMax, auctionId);
        }
        if (remaining.isEmpty()) {
            auction.setHighestBidderId(null);
            auction.setCurrentPrice(auction.getStartingPrice());
            auction.setReserveMet(false);
        } else {
            ProxyBid topLeader = remaining.get(0);
            // Chỉ người dẫn đầu hiện tại mới giữ tiền đóng băng
            if (bidderWasLeader) {
                freezeBidder(topLeader.getBidderId(), topLeader.getMaxAmount(), auctionId);
            }
            auction.setHighestBidderId(topLeader.getBidderId());

            long newPrice = auction.getStartingPrice();
            if (remaining.size() > 1) {
                ProxyBid secondLeader = remaining.get(1);
                newPrice = Math.min(topLeader.getMaxAmount(), secondLeader.getMaxAmount() + MoneyUtil.calculateBidIncrement(secondLeader.getMaxAmount()));
            }

            if (auction.getReservePrice() != null && topLeader.getMaxAmount() >= auction.getReservePrice()) {
                auction.setReserveMet(true);
                if (newPrice < auction.getReservePrice()) {
                    newPrice = Math.min(topLeader.getMaxAmount(), auction.getReservePrice());
                }
            } else {
                auction.setReserveMet(false);
            }
            auction.setCurrentPrice(newPrice);
            auction.setStepPrice(MoneyUtil.calculateBidIncrement(newPrice));
        }

        auction.setStepPrice(MoneyUtil.calculateBidIncrement(auction.getCurrentPrice()));
        auction.setBidCount(Math.max(0, auction.getBidCount() - 1));
        auctionRepository.save(auction);

        String leaderMasked = auction.getHighestBidderId() != null
                ? userRepository.findById(auction.getHighestBidderId()).map(u -> StringUtil.maskUsername(u.getUsername())).orElse("***")
                : "Chưa có";

        notifyRealtime(auctionId, auction.getCurrentPrice(), auction.getBidCount(), leaderMasked, auction.isReserveMet());

        evictAuctionCaches();

        auditLogFacade.log("BID_RETRACTED", bidderId, "Auction", auctionId,
                "Người dùng #" + bidderId + " rút lại giá với lý do: " + reason);
    }
}
