package com.auction.user.service;

import com.auction.auction.entity.Auction;
import com.auction.auction.entity.AuctionStatus;
import com.auction.auction.repository.AuctionRepository;
import com.auction.audit.facade.AuditLogFacade;
import com.auction.bidding.entity.Bid;
import com.auction.bidding.entity.ProxyBid;
import com.auction.bidding.repository.BidRepository;
import com.auction.bidding.repository.ProxyBidRepository;
import com.auction.catalog.entity.Item;
import com.auction.catalog.repository.ItemRepository;
import com.auction.common.config.CacheInvalidator;
import com.auction.common.util.MoneyUtil;
import com.auction.notification.facade.NotificationFacade;
import com.auction.order.entity.Order;
import com.auction.order.entity.OrderStatus;
import com.auction.order.repository.OrderRepository;
import com.auction.realtime.dto.LiveRefreshEvent;
import com.auction.user.entity.User;
import com.auction.user.entity.UserRole;
import com.auction.user.entity.UserStatus;
import com.auction.user.repository.UserRepository;
import com.auction.wallet.facade.WalletFacade;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Xử lý hậu quả khi Admin khóa vĩnh viễn (BANNED) một tài khoản.
 *
 * Nguyên tắc:
 * - Bảo vệ bên vô tội trước tiên, không để kẹt tiền trong Escrow.
 * - Phiên chưa kết thúc của Seller bị khóa: hủy và hoàn tiền đóng băng.
 * - ProxyBid của Buyer bị khóa: xóa khỏi các phiên đang chạy, tính lại người dẫn đầu.
 * - Đơn chưa giao (AWAITING_PAYMENT/PAID): hủy/hoàn tiền phù hợp.
 * - Đơn đang giao/đã giao/tranh chấp: giữ tiếp tục xử lý theo luồng 7 ngày / 48 giờ,
 *   chỉ gửi cảnh báo cho các bên và Admin.
 */
@Service
public class AccountBanService {

    private final UserRepository userRepository;
    private final ItemRepository itemRepository;
    private final AuctionRepository auctionRepository;
    private final ProxyBidRepository proxyBidRepository;
    private final BidRepository bidRepository;
    private final OrderRepository orderRepository;
    private final WalletFacade walletFacade;
    private final NotificationFacade notificationFacade;
    private final AuditLogFacade auditLogFacade;
    private final CacheInvalidator cacheInvalidator;
    private final ApplicationEventPublisher eventPublisher;

    public AccountBanService(
            UserRepository userRepository,
            ItemRepository itemRepository,
            AuctionRepository auctionRepository,
            ProxyBidRepository proxyBidRepository,
            BidRepository bidRepository,
            OrderRepository orderRepository,
            WalletFacade walletFacade,
            NotificationFacade notificationFacade,
            AuditLogFacade auditLogFacade,
            CacheInvalidator cacheInvalidator,
            ApplicationEventPublisher eventPublisher) {
        this.userRepository = userRepository;
        this.itemRepository = itemRepository;
        this.auctionRepository = auctionRepository;
        this.proxyBidRepository = proxyBidRepository;
        this.bidRepository = bidRepository;
        this.orderRepository = orderRepository;
        this.walletFacade = walletFacade;
        this.notificationFacade = notificationFacade;
        this.auditLogFacade = auditLogFacade;
        this.cacheInvalidator = cacheInvalidator;
        this.eventPublisher = eventPublisher;
    }

    /** Gom các đối tượng bị ảnh hưởng để đẩy tín hiệu tự động refresh màn hình. */
    private static class RefreshCollector {
        final Set<Long> auctionIds = new LinkedHashSet<>();
        final Set<Long> orderIds = new LinkedHashSet<>();
        final Set<Long> userIds = new LinkedHashSet<>();
        final Set<Long> bannedUserIds = new LinkedHashSet<>();

        void addAuction(Long auctionId) {
            if (auctionId != null) auctionIds.add(auctionId);
        }

        void addOrder(Long orderId, Long buyerId, Long sellerId) {
            if (orderId != null) orderIds.add(orderId);
            if (buyerId != null) userIds.add(buyerId);
            if (sellerId != null) userIds.add(sellerId);
        }

        void addUser(Long userId) {
            if (userId != null) userIds.add(userId);
        }

        void addBannedUser(Long userId) {
            if (userId != null) {
                bannedUserIds.add(userId);
                userIds.add(userId);
            }
        }

        void publish(ApplicationEventPublisher publisher) {
            if (publisher == null || (auctionIds.isEmpty() && orderIds.isEmpty()
                    && userIds.isEmpty() && bannedUserIds.isEmpty())) {
                return;
            }
            publisher.publishEvent(new LiveRefreshEvent(auctionIds, orderIds, userIds, bannedUserIds));
        }
    }

    /**
     * Admin đổi trạng thái tài khoản giữa 3 trạng thái: ACTIVE, RESTRICTED_BIDDING, BANNED.
     * - Chuyển sang BANNED: chạy đầy đủ quy trình dọn dẹp như banUser.
     * - Chuyển sang ACTIVE / RESTRICTED_BIDDING: chỉ đổi trạng thái, ghi audit và phát tín hiệu
     *   để màn hình đang mở của chính người dùng đó tự cập nhật (không hủy phiên đăng nhập).
     */
    @Transactional
    public User changeUserStatus(Long userId, UserStatus newStatus, Long adminId) {
        if (newStatus == null) {
            throw new IllegalArgumentException("Trạng thái tài khoản không hợp lệ.");
        }
        // Khóa dòng user để thao tác đổi trạng thái không race với đặt giá / nâng gậy / khóa khác.
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy người dùng #" + userId));

        if (user.getRole() == UserRole.ROLE_ADMIN) {
            throw new IllegalStateException("Không thể thay đổi trạng thái tài khoản Admin.");
        }

        if (newStatus == UserStatus.BANNED) {
            if (user.getStatus() != UserStatus.BANNED) {
                banUser(userId, adminId);
            }
            return user;
        }

        UserStatus oldStatus = user.getStatus();
        if (oldStatus == newStatus) {
            return user;
        }

        user.setStatus(newStatus);
        User saved = userRepository.save(user);

        String action = newStatus == UserStatus.RESTRICTED_BIDDING
                ? "USER_RESTRICTED_BIDDING"
                : "USER_ACTIVATED";
        auditLogFacade.log(action, adminId, "User", userId,
                "Admin đổi trạng thái tài khoản " + user.getUsername()
                        + " từ " + oldStatus + " sang " + newStatus);

        RefreshCollector refresh = new RefreshCollector();
        refresh.addUser(userId);
        refresh.publish(eventPublisher);
        return saved;
    }

    @Transactional
    public void banUser(Long userId, Long adminId) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy người dùng #" + userId));
        if (user.getRole() == UserRole.ROLE_ADMIN) {
            throw new IllegalStateException("Không thể khóa tài khoản Admin.");
        }

        user.setStatus(UserStatus.BANNED);
        userRepository.save(user);

        RefreshCollector refresh = new RefreshCollector();
        cleanupSellerAuctions(user, adminId, refresh);
        cleanupBuyerProxyBids(user, adminId, refresh);
        cleanupOrders(user, adminId, refresh);

        auditLogFacade.log("USER_BANNED", adminId, "User", userId,
                "Admin khóa vĩnh viễn tài khoản " + user.getUsername()
                        + " và dọn dẹp phiên đấu giá / đơn hàng liên quan");

        // Gửi tín hiệu để chính màn hình của tài khoản bị khóa tự chuyển về trang đăng nhập,
        // và các màn hình người mua / người bán / admin liên quan tự reload dữ liệu mới.
        // Listener sẽ gửi WebSocket trước rồi mới hủy toàn bộ HttpSession sau khi commit.
        refresh.addBannedUser(userId);
        refresh.publish(eventPublisher);
    }

    // ---------------------------------------------------------------------
    // A. Phiên đấu giá của người bán bị khóa
    // ---------------------------------------------------------------------

    private void cleanupSellerAuctions(User seller, Long adminId, RefreshCollector refresh) {
        List<Item> items = itemRepository.findBySellerIdOrderByCreatedAtDesc(seller.getId());
        for (Item item : items) {
            List<Auction> auctions = auctionRepository.findByItemIdOrderByCreatedAtDesc(item.getId());
            for (Auction listed : auctions) {
                // Khóa lại từng phiên trước khi hủy để không race với đặt giá / scheduler / duyệt phiên.
                Auction auction = auctionRepository.findByIdForUpdate(listed.getId()).orElse(null);
                if (auction == null) {
                    continue;
                }
                AuctionStatus status = auction.getStatus();
                if (status == AuctionStatus.PENDING_APPROVAL) {
                    rejectPendingAuctionOfBannedSeller(auction, seller, adminId, refresh);
                } else if (status == AuctionStatus.SCHEDULED) {
                    cancelScheduledAuctionOfBannedSeller(auction, seller, adminId, refresh);
                } else if (status == AuctionStatus.ACTIVE) {
                    cancelActiveAuctionOfBannedSeller(auction, seller, adminId, refresh);
                }
            }
        }
    }

    private void rejectPendingAuctionOfBannedSeller(Auction auction, User seller, Long adminId,
                                                     RefreshCollector refresh) {
        refresh.addAuction(auction.getId());
        refresh.addUser(seller.getId());
        String reason = "Người bán bị khóa tài khoản vĩnh viễn";
        auction.setStatus(AuctionStatus.REJECTED);
        auction.setRejectionReason(reason);
        auctionRepository.save(auction);
        evictAuctionCaches();

        notificationFacade.sendNotification(seller.getId(), "GENERAL",
                "Phiên đấu giá #" + auction.getId() + " đã bị từ chối",
                "Phiên đấu giá đang chờ duyệt đã bị hủy do tài khoản của bạn bị khóa vĩnh viễn.",
                "/auctions/" + auction.getId());

        auditLogFacade.log("AUCTION_REJECTED_SELLER_BANNED", adminId, "Auction", auction.getId(),
                "Từ chối phiên chờ duyệt #" + auction.getId() + " do người bán #" + seller.getId() + " bị khóa");
    }

    private void cancelScheduledAuctionOfBannedSeller(Auction auction, User seller, Long adminId,
                                                       RefreshCollector refresh) {
        refresh.addAuction(auction.getId());
        refresh.addUser(seller.getId());
        String reason = "Người bán bị khóa tài khoản vĩnh viễn";
        auction.setStatus(AuctionStatus.CANCELED);
        auction.setRejectionReason(reason);
        auctionRepository.save(auction);
        evictAuctionCaches();

        notificationFacade.sendNotification(seller.getId(), "GENERAL",
                "Phiên đấu giá #" + auction.getId() + " đã bị hủy",
                "Phiên đấu giá đã lên lịch đã bị hủy do tài khoản của bạn bị khóa vĩnh viễn.",
                "/auctions/" + auction.getId());

        auditLogFacade.log("AUCTION_CANCELED_SELLER_BANNED", adminId, "Auction", auction.getId(),
                "Hủy phiên đã lên lịch #" + auction.getId() + " do người bán #" + seller.getId() + " bị khóa");
    }

    private void cancelActiveAuctionOfBannedSeller(Auction auction, User seller, Long adminId,
                                                    RefreshCollector refresh) {
        refresh.addAuction(auction.getId());
        refresh.addUser(seller.getId());
        String reason = "Người bán bị khóa tài khoản vĩnh viễn";

        Set<Long> participantIds = collectAuctionParticipants(auction.getId());
        for (Long participantId : participantIds) {
            refresh.addUser(participantId);
        }

        // Hoàn 100% khoản tiền đang đóng băng của người đang dẫn đầu (nếu có).
        Long leaderId = auction.getHighestBidderId();
        long frozen = 0L;
        if (leaderId != null) {
            ProxyBid topProxy = proxyBidRepository
                    .findTopByAuctionIdOrderByMaxAmountDescCreatedAtAsc(auction.getId())
                    .orElse(null);
            if (topProxy != null && topProxy.getBidderId().equals(leaderId)) {
                frozen = topProxy.getMaxAmount();
                if (frozen > 0) {
                    walletFacade.unfreezeFunds(leaderId, frozen, "BAN_SELLER_AUCTION_RELEASE_"
                            + auction.getId() + "_" + leaderId + "_" + UUID.randomUUID());
                }
            }
        }

        // Xóa toàn bộ ProxyBid của phiên đã hủy để không tự kích hoạt lại.
        List<ProxyBid> proxies = proxyBidRepository.findByAuctionIdOrderByMaxAmountDesc(auction.getId());
        for (ProxyBid proxy : proxies) {
            proxyBidRepository.delete(proxy);
        }

        auction.setStatus(AuctionStatus.CANCELED);
        auction.setRejectionReason(reason);
        auctionRepository.save(auction);
        evictAuctionCaches();

        String content = "Phiên đấu giá #" + auction.getId() + " đã bị hủy do người bán bị khóa tài khoản vĩnh viễn."
                + (frozen > 0 ? " Khoản tiền đóng băng " + MoneyUtil.formatVnd(frozen) + " đã được hoàn về ví khả dụng của bạn." : "");
        for (Long participantId : participantIds) {
            if (participantId != null && !participantId.equals(seller.getId())) {
                notificationFacade.sendNotification(participantId, "GENERAL",
                        "Phiên đấu giá #" + auction.getId() + " đã bị hủy",
                        content,
                        "/auctions/" + auction.getId());
            }
        }
        notificationFacade.sendNotification(seller.getId(), "GENERAL",
                "Phiên đấu giá #" + auction.getId() + " đã bị hủy",
                "Phiên đấu giá đang diễn ra đã bị hủy do tài khoản của bạn bị khóa vĩnh viễn."
                        + (frozen > 0 ? " Tiền đóng băng của người dẫn đầu đã được hoàn trả." : ""),
                "/auctions/" + auction.getId());

        auditLogFacade.log("AUCTION_CANCELED_SELLER_BANNED", adminId, "Auction", auction.getId(),
                "Hủy phiên đang diễn ra #" + auction.getId() + " do người bán #" + seller.getId()
                        + " bị khóa. Hoàn đóng băng cho người dẫn đầu: " + frozen);
    }

    private Set<Long> collectAuctionParticipants(Long auctionId) {
        Set<Long> ids = new LinkedHashSet<>();
        for (ProxyBid proxy : proxyBidRepository.findByAuctionIdOrderByMaxAmountDesc(auctionId)) {
            ids.add(proxy.getBidderId());
        }
        for (Bid bid : bidRepository.findByAuctionIdOrderByBidTimeDesc(auctionId)) {
            ids.add(bid.getBidderId());
        }
        return ids;
    }

    // ---------------------------------------------------------------------
    // B. ProxyBid của người dùng bị khóa trên các phiên của người khác
    // ---------------------------------------------------------------------

    private void cleanupBuyerProxyBids(User bidder, Long adminId, RefreshCollector refresh) {
        List<ProxyBid> proxies = proxyBidRepository.findByBidderId(bidder.getId());
        for (ProxyBid listedProxy : proxies) {
            Auction auction = auctionRepository.findByIdForUpdate(listedProxy.getAuctionId()).orElse(null);
            if (auction == null) {
                proxyBidRepository.delete(listedProxy);
                continue;
            }

            // Đọc lại ProxyBid sau khi đã khóa phiên để không xử lý dữ liệu cũ (có thể đã bị thay đổi/xóa).
            ProxyBid proxy = proxyBidRepository
                    .findByAuctionIdAndBidderId(listedProxy.getAuctionId(), bidder.getId())
                    .orElse(null);
            if (proxy == null) {
                continue;
            }

            boolean isActiveLeader = auction.getStatus() == AuctionStatus.ACTIVE
                    && auction.getHighestBidderId() != null
                    && auction.getHighestBidderId().equals(bidder.getId());

            if (!isActiveLeader) {
                // Đã đặt nhưng không dẫn đầu (hoặc phiên không còn hoạt động): xóa ProxyBid để không tự kích hoạt lại.
                proxyBidRepository.delete(proxy);
                continue;
            }

            // Đang dẫn đầu phiên ACTIVE: loại ProxyBid và tính lại người dẫn đầu & giá.
            refresh.addAuction(auction.getId());
            List<ProxyBid> all = proxyBidRepository.findByAuctionIdOrderByMaxAmountDesc(auction.getId());
            List<ProxyBid> remaining = all.stream()
                    .filter(p -> !p.getBidderId().equals(bidder.getId()))
                    .sorted(Comparator.comparingLong(ProxyBid::getMaxAmount).reversed()
                            .thenComparing(ProxyBid::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();

            // Hoàn 100% tiền đóng băng của người bị khóa.
            if (proxy.getMaxAmount() > 0) {
                walletFacade.unfreezeFunds(bidder.getId(), proxy.getMaxAmount(),
                        "BAN_BUYER_BID_RELEASE_" + auction.getId() + "_" + bidder.getId() + "_" + UUID.randomUUID());
            }
            proxyBidRepository.delete(proxy);

            if (remaining.isEmpty()) {
                for (Long participantId : collectAuctionParticipants(auction.getId())) {
                    refresh.addUser(participantId);
                }
                auction.setHighestBidderId(null);
                auction.setCurrentPrice(auction.getStartingPrice());
                auction.setStepPrice(MoneyUtil.calculateBidIncrement(auction.getStartingPrice()));
                auction.setReserveMet(false);
                auction.setBidCount(Math.max(0, auction.getBidCount() - 1));
                auctionRepository.save(auction);
                evictAuctionCaches();

                // Không gửi cho tài khoản bị khóa; thông báo cho những người tham gia còn lại.
                notifyAuctionParticipantsAfterLeaderRemoved(auction,
                        Collections.singleton(bidder.getId()));
                auditLogFacade.log("PROXY_BID_REMOVED_BUYER_BANNED", adminId, "Auction", auction.getId(),
                        "Xóa ProxyBid của người mua #" + bidder.getId() + " bị khóa; phiên về trạng thái chưa có người dẫn đầu");
                continue;
            }

            ProxyBid topLeader = remaining.get(0);
            long newPrice = auction.getStartingPrice();
            if (remaining.size() > 1) {
                ProxyBid secondLeader = remaining.get(1);
                newPrice = Math.min(topLeader.getMaxAmount(),
                        secondLeader.getMaxAmount() + MoneyUtil.calculateBidIncrement(secondLeader.getMaxAmount()));
            }

            if (auction.getReservePrice() != null && topLeader.getMaxAmount() >= auction.getReservePrice()) {
                auction.setReserveMet(true);
                if (newPrice < auction.getReservePrice()) {
                    newPrice = Math.min(topLeader.getMaxAmount(), auction.getReservePrice());
                }
            } else {
                auction.setReserveMet(false);
            }

            // Người dẫn đầu mới phải đóng băng lại mức trần của họ.
            if (topLeader.getMaxAmount() > 0) {
                walletFacade.freezeFunds(topLeader.getBidderId(), topLeader.getMaxAmount(),
                        "BAN_BUYER_NEW_LEADER_FREEZE_" + auction.getId() + "_" + topLeader.getBidderId()
                                + "_" + UUID.randomUUID());
            }

            auction.setHighestBidderId(topLeader.getBidderId());
            auction.setCurrentPrice(newPrice);
            auction.setStepPrice(MoneyUtil.calculateBidIncrement(newPrice));
            auction.setBidCount(Math.max(0, auction.getBidCount() - 1));
            auctionRepository.save(auction);
            evictAuctionCaches();

            refresh.addUser(topLeader.getBidderId());
            for (Long participantId : collectAuctionParticipants(auction.getId())) {
                refresh.addUser(participantId);
            }
            notificationFacade.sendNotification(topLeader.getBidderId(), "GENERAL",
                    "Bạn đã trở thành người dẫn đầu phiên đấu giá #" + auction.getId(),
                    "Người dẫn đầu trước đó đã bị khóa tài khoản. Bạn hiện đang dẫn đầu với mức giá "
                            + MoneyUtil.formatVnd(newPrice) + ".",
                    "/auctions/" + auction.getId());
            Set<Long> alreadyNotified = new HashSet<>();
            alreadyNotified.add(topLeader.getBidderId());
            alreadyNotified.add(bidder.getId());
            notifyAuctionParticipantsAfterLeaderRemoved(auction, alreadyNotified);

            auditLogFacade.log("PROXY_BID_REMOVED_BUYER_BANNED", adminId, "Auction", auction.getId(),
                    "Xóa ProxyBid của người mua #" + bidder.getId() + " bị khóa; người dẫn đầu mới #"
                            + topLeader.getBidderId() + ", giá " + newPrice);
        }
    }

    private void notifyAuctionParticipantsAfterLeaderRemoved(Auction auction, Set<Long> alreadyNotified) {
        Set<Long> participants = collectAuctionParticipants(auction.getId());
        for (Long participantId : participants) {
            if (participantId == null || alreadyNotified.contains(participantId)) {
                continue;
            }
            notificationFacade.sendNotification(participantId, "GENERAL",
                    "Cập nhật phiên đấu giá #" + auction.getId(),
                    "Người dẫn đầu trước đó đã bị khóa tài khoản. Giá hiện tại của phiên là "
                            + MoneyUtil.formatVnd(auction.getCurrentPrice()) + ".",
                    "/auctions/" + auction.getId());
        }
    }

    // ---------------------------------------------------------------------
    // C. Đơn hàng liên quan (Seller hoặc Buyer bị khóa)
    // ---------------------------------------------------------------------

    private void cleanupOrders(User user, Long adminId, RefreshCollector refresh) {
        Set<Long> processed = new HashSet<>();
        for (Order order : orderRepository.findByBuyerIdOrderByCreatedAtDesc(user.getId())) {
            if (processed.add(order.getId())) {
                Order locked = orderRepository.findByIdForUpdate(order.getId()).orElse(null);
                if (locked != null) {
                    handleOrderOnBan(locked, false, user, adminId, refresh);
                }
            }
        }
        for (Order order : orderRepository.findBySellerIdOrderByCreatedAtDesc(user.getId())) {
            if (processed.add(order.getId())) {
                Order locked = orderRepository.findByIdForUpdate(order.getId()).orElse(null);
                if (locked != null) {
                    handleOrderOnBan(locked, true, user, adminId, refresh);
                }
            }
        }
    }

    private void handleOrderOnBan(Order order, boolean bannedIsSeller, User bannedUser, Long adminId,
                                  RefreshCollector refresh) {
        // Cả người mua và người bán đều cần cập nhật ngay màn hình đơn hàng liên quan.
        refresh.addOrder(order.getId(), order.getBuyerId(), order.getSellerId());
        OrderStatus status = order.getStatus();
        switch (status) {
            case AWAITING_PAYMENT -> handleAwaitingPaymentOnBan(order, bannedIsSeller, bannedUser, adminId);
            case PAID -> {
                if (bannedIsSeller) {
                    refundPaidOrderOnSellerBan(order, bannedUser, adminId);
                } else {
                    pausePaidOrderOnBuyerBan(order, bannedUser, adminId);
                }
            }
            case SHIPPED, DELIVERED -> handleInTransitOrderOnBan(order, bannedIsSeller, bannedUser, adminId);
            case DISPUTED -> handleDisputedOrderOnBan(order, bannedIsSeller, bannedUser, adminId);
            case COMPLETED, REFUNDED, CANCELLED_UNPAID -> {
                // Không hồi tố các đơn đã hoàn tất / hoàn tiền / hủy quá hạn.
            }
        }
    }

    private void handleAwaitingPaymentOnBan(Order order, boolean bannedIsSeller, User bannedUser, Long adminId) {
        // Hủy đơn và hoàn khoản tiền đã đóng băng (nếu là đơn đấu giá / Mua Ngay).
        walletFacade.unfreezeFunds(order.getBuyerId(), order.getFinalPrice(),
                "BAN_ORDER_UNPAID_RELEASE_" + order.getId() + "_" + UUID.randomUUID());
        order.setStatus(OrderStatus.CANCELLED_UNPAID);
        orderRepository.save(order);

        if (bannedIsSeller) {
            notificationFacade.sendNotification(order.getBuyerId(), "GENERAL",
                    "Đơn hàng #" + order.getId() + " đã bị hủy",
                    "Đơn hàng đã bị hủy do người bán bị khóa tài khoản vĩnh viễn. Khoản tiền đóng băng của bạn đã được hoàn về ví khả dụng và bạn không bị phạt strike.",
                    "/orders/" + order.getId());
            notificationFacade.sendNotification(bannedUser.getId(), "GENERAL",
                    "Đơn hàng #" + order.getId() + " đã bị hủy",
                    "Đơn hàng ở trạng thái chờ thanh toán đã bị hủy do tài khoản của bạn bị khóa vĩnh viễn. Người mua không bị phạt strike.",
                    "/orders/" + order.getId());
            auditLogFacade.log("ORDER_CANCELED_SELLER_BANNED", adminId, "Order", order.getId(),
                    "Hủy đơn chờ thanh toán #" + order.getId() + " do người bán #" + bannedUser.getId()
                            + " bị khóa; hoàn đóng băng cho người mua, không phạt strike");
        } else {
            notificationFacade.sendNotification(order.getSellerId(), "GENERAL",
                    "Đơn hàng #" + order.getId() + " đã bị hủy",
                    "Đơn hàng đã bị hủy do người mua bị khóa tài khoản vĩnh viễn. Bạn có thể mở bán lại (Relist) sản phẩm này.",
                    "/orders/" + order.getId());
            notificationFacade.sendNotification(bannedUser.getId(), "GENERAL",
                    "Đơn hàng #" + order.getId() + " đã bị hủy",
                    "Đơn hàng chờ thanh toán đã bị hủy do tài khoản của bạn bị khóa vĩnh viễn. Khoản tiền đóng băng đã được hoàn về ví khả dụng.",
                    "/orders/" + order.getId());
            auditLogFacade.log("ORDER_CANCELED_BUYER_BANNED", adminId, "Order", order.getId(),
                    "Hủy đơn chờ thanh toán #" + order.getId() + " do người mua #" + bannedUser.getId()
                            + " bị khóa; hoàn đóng băng và mở quyền Relist cho người bán");
        }
    }

    private void refundPaidOrderOnSellerBan(Order order, User seller, Long adminId) {
        walletFacade.refundOrder(order.getBuyerId(), order.getId(), order.getTotalAmount(),
                "BAN_SELLER_ORDER_REFUND_" + order.getId() + "_" + UUID.randomUUID());
        order.setStatus(OrderStatus.REFUNDED);
        orderRepository.save(order);

        notificationFacade.sendNotification(order.getBuyerId(), "GENERAL",
                "Đơn hàng #" + order.getId() + " đã được hoàn tiền",
                "Người bán đã bị khóa tài khoản vĩnh viễn trước khi giao hàng. Toàn bộ số tiền "
                        + MoneyUtil.formatVnd(order.getTotalAmount()) + " đã được hoàn 100% về ví khả dụng của bạn.",
                "/wallet");
        notificationFacade.sendNotification(seller.getId(), "GENERAL",
                "Đơn hàng #" + order.getId() + " đã bị hủy và hoàn tiền",
                "Đơn hàng đã thanh toán nhưng chưa giao đã bị hủy do tài khoản của bạn bị khóa vĩnh viễn. Toàn bộ tiền hàng + phí vận chuyển đã được hoàn cho người mua.",
                "/orders/" + order.getId());

        auditLogFacade.log("ORDER_REFUNDED_SELLER_BANNED", adminId, "Order", order.getId(),
                "Hủy đơn đã thanh toán #" + order.getId() + " và hoàn 100% (" + order.getTotalAmount()
                        + ") cho người mua do người bán #" + seller.getId() + " bị khóa");
    }

    private void pausePaidOrderOnBuyerBan(Order order, User buyer, Long adminId) {
        notificationFacade.sendNotification(order.getSellerId(), "GENERAL",
                "Tạm dừng giao hàng đơn #" + order.getId(),
                "Người mua của đơn hàng #" + order.getId() + " vừa bị khóa tài khoản. Vui lòng KHOAN GỬI HÀNG cho đến khi Admin rà soát xong nguồn tiền và lý do khóa.",
                "/orders/" + order.getId());
        notificationFacade.sendNotification(buyer.getId(), "GENERAL",
                "Đơn hàng #" + order.getId() + " đang được Admin rà soát",
                "Tài khoản của bạn đã bị khóa. Đơn hàng đã thanh toán đang tạm dừng giao để Admin rà soát trước khi có quyết định hủy & hoàn tiền hoặc tiếp tục xử lý.",
                "/orders/" + order.getId());
        notifyAdmins("Admin cần rà soát đơn hàng #" + order.getId(),
                "Người mua #" + buyer.getId() + " (" + buyer.getUsername() + ") bị khóa khi đơn hàng #"
                        + order.getId() + " đang ở trạng thái PAID. Vui lòng rà soát nguồn tiền/lý do khóa; nếu gian lận hãy hủy & hoàn tiền cho người mua và cho phép người bán Relist.",
                "/admin#orders");

        auditLogFacade.log("ORDER_PAUSED_BUYER_BANNED", adminId, "Order", order.getId(),
                "Tạm dừng giao đơn PAID #" + order.getId() + " do người mua #" + buyer.getId()
                        + " bị khóa; chờ Admin rà soát");
    }

    private void handleInTransitOrderOnBan(Order order, boolean bannedIsSeller, User bannedUser, Long adminId) {
        if (bannedIsSeller) {
            notificationFacade.sendNotification(order.getBuyerId(), "GENERAL",
                    "Người bán bị khóa – đơn hàng #" + order.getId() + " vẫn đang giao",
                    "Người bán của đơn hàng #" + order.getId() + " đã bị khóa tài khoản, nhưng hàng đã gửi đi. Bạn vẫn có thể xác nhận nhận hàng khi nhận được, hoặc gửi khiếu nại nếu hàng có vấn đề.",
                    "/orders/" + order.getId());
            notifyAdmins("Đơn đang giao #" + order.getId() + " – người bán bị khóa",
                    "Người bán #" + bannedUser.getId() + " bị khóa khi đơn #" + order.getId()
                            + " đang ở trạng thái " + order.getStatus() + ". Không hủy ngay; theo dõi xác nhận nhận hàng hoặc khiếu nại của người mua.",
                    "/admin#orders");
            auditLogFacade.log("ORDER_IN_TRANSIT_SELLER_BANNED", adminId, "Order", order.getId(),
                    "Người bán #" + bannedUser.getId() + " bị khóa khi đơn #" + order.getId() + " đang giao; giữ nguyên trạng thái");
        } else {
            notificationFacade.sendNotification(order.getSellerId(), "GENERAL",
                    "Người mua bị khóa – tiếp tục giao đơn hàng #" + order.getId(),
                    "Người mua của đơn #" + order.getId() + " đã bị khóa tài khoản nhưng hàng đang giao. Bạn tiếp tục giao bình thường; sau 7 ngày hệ thống sẽ tự động xác nhận hoàn tất và giải ngân nếu không có tranh chấp.",
                    "/orders/" + order.getId());
            notifyAdmins("Đơn đang giao #" + order.getId() + " – người mua bị khóa",
                    "Người mua #" + bannedUser.getId() + " bị khóa khi đơn #" + order.getId()
                            + " đang ở trạng thái " + order.getStatus() + ". Cho phép giao tiếp; quá 7 ngày scheduler sẽ tự hoàn tất và giải ngân cho người bán.",
                    "/admin#orders");
            auditLogFacade.log("ORDER_IN_TRANSIT_BUYER_BANNED", adminId, "Order", order.getId(),
                    "Người mua #" + bannedUser.getId() + " bị khóa khi đơn #" + order.getId() + " đang giao; tiếp tục giao và auto-complete sau 7 ngày");
        }
    }

    private void handleDisputedOrderOnBan(Order order, boolean bannedIsSeller, User bannedUser, Long adminId) {
        if (bannedIsSeller) {
            notifyAdmins("Ưu tiên xử lý tranh chấp đơn #" + order.getId() + " – người bán bị khóa",
                    "Người bán #" + bannedUser.getId() + " bị khóa khi đơn #" + order.getId()
                            + " đang DISPUTED. Vui lòng ưu tiên xem xét bằng chứng; nếu khóa do gian lận hãy phán quyết thắng cho người mua và hoàn tiền (REFUNDED).",
                    "/admin#complaints");
            notificationFacade.sendNotification(order.getBuyerId(), "GENERAL",
                    "Tranh chấp đơn hàng #" + order.getId() + " được ưu tiên xử lý",
                    "Người bán trong đơn hàng bị khiếu nại đã bị khóa tài khoản. Khiếu nại của bạn vẫn được Admin ưu tiên xử lý theo bằng chứng hiện có.",
                    "/orders/" + order.getId());
            auditLogFacade.log("ORDER_DISPUTED_SELLER_BANNED", adminId, "Order", order.getId(),
                    "Người bán #" + bannedUser.getId() + " bị khóa khi đơn #" + order.getId() + " đang DISPUTED; cảnh báo Admin ưu tiên xử lý");
        } else {
            notifyAdmins("Phân xử tranh chấp đơn #" + order.getId() + " – người mua bị khóa",
                    "Người mua #" + bannedUser.getId() + " bị khóa khi đơn #" + order.getId()
                            + " đang DISPUTED. Người mua không thể phản hồi thêm; vui lòng Admin tự phán xử dựa trên bằng chứng hiện có để không treo vô hạn.",
                    "/admin#complaints");
            notificationFacade.sendNotification(order.getSellerId(), "GENERAL",
                    "Tranh chấp đơn hàng #" + order.getId() + " sẽ do Admin phân xử",
                    "Người mua trong đơn hàng bị khiếu nại đã bị khóa tài khoản. Admin sẽ tự phân xử dựa trên bằng chứng hiện có mà không chờ phản hồi từ người mua.",
                    "/orders/" + order.getId());
            auditLogFacade.log("ORDER_DISPUTED_BUYER_BANNED", adminId, "Order", order.getId(),
                    "Người mua #" + bannedUser.getId() + " bị khóa khi đơn #" + order.getId() + " đang DISPUTED; cảnh báo Admin tự phân xử");
        }
    }

    /**
     * Admin hủy & hoàn tiền đơn đã thanh toán (PAID) của người mua bị khóa (khi rà soát thấy gian lận).
     * Sau khi đơn chuyển REFUNDED, người bán có thể Relist sản phẩm.
     */
    @Transactional
    public Order adminRefundOrderForBannedBuyer(Long orderId, Long adminId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));

        if (order.getStatus() != OrderStatus.PAID) {
            throw new IllegalStateException("Chỉ có thể hủy & hoàn tiền đơn đang ở trạng thái PAID (chưa giao hàng).");
        }

        User buyer = userRepository.findById(order.getBuyerId()).orElse(null);
        if (buyer == null || buyer.getStatus() != UserStatus.BANNED) {
            throw new IllegalStateException("Người mua của đơn hàng này không ở trạng thái bị khóa vĩnh viễn.");
        }

        walletFacade.refundOrder(buyer.getId(), order.getId(), order.getTotalAmount(),
                "ADMIN_BANNED_BUYER_REFUND_" + order.getId() + "_" + UUID.randomUUID());
        order.setStatus(OrderStatus.REFUNDED);
        orderRepository.save(order);

        notificationFacade.sendNotification(order.getSellerId(), "GENERAL",
                "Đơn hàng #" + order.getId() + " đã bị hủy và hoàn tiền",
                "Đơn hàng đã được Admin hủy do người mua bị khóa tài khoản. Toàn bộ tiền đã được hoàn cho người mua; bạn có thể mở bán lại (Relist) sản phẩm.",
                "/orders/" + order.getId());
        notificationFacade.sendNotification(buyer.getId(), "GENERAL",
                "Đơn hàng #" + order.getId() + " đã được hoàn tiền",
                "Đơn hàng đã bị Admin hủy do tài khoản bị khóa. Số tiền "
                        + MoneyUtil.formatVnd(order.getTotalAmount()) + " đã được hoàn về ví khả dụng.",
                "/wallet");

        auditLogFacade.log("ORDER_REFUNDED_BANNED_BUYER", adminId, "Order", order.getId(),
                "Admin hủy đơn PAID #" + order.getId() + " và hoàn 100% (" + order.getTotalAmount()
                        + ") cho người mua #" + buyer.getId() + " đang bị khóa; mở quyền Relist cho người bán");

        RefreshCollector refresh = new RefreshCollector();
        refresh.addOrder(order.getId(), order.getBuyerId(), order.getSellerId());
        refresh.publish(eventPublisher);
        return order;
    }

    private void notifyAdmins(String title, String content, String url) {
        for (User u : userRepository.findAll()) {
            if (u.getRole() == UserRole.ROLE_ADMIN) {
                notificationFacade.sendNotification(u.getId(), "GENERAL", title, content, url);
            }
        }
    }

    private void evictAuctionCaches() {
        if (cacheInvalidator != null) {
            cacheInvalidator.evictAuctionCaches();
        }
    }
}
