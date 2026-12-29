package com.auction.auction.scheduler;

import com.auction.auction.entity.Auction;
import com.auction.auction.entity.AuctionStatus;
import com.auction.auction.repository.AuctionRepository;
import com.auction.audit.facade.AuditLogFacade;
import com.auction.catalog.entity.Item;
import com.auction.catalog.repository.ItemRepository;
import com.auction.common.util.MoneyUtil;
import com.auction.notification.facade.NotificationFacade;
import com.auction.order.entity.Order;
import com.auction.order.entity.OrderStatus;
import com.auction.order.entity.PurchaseType;
import com.auction.order.repository.OrderRepository;
import com.auction.order.service.OrderService;
import com.auction.bidding.entity.ProxyBid;
import com.auction.bidding.repository.ProxyBidRepository;
import com.auction.common.config.CacheInvalidator;
import com.auction.wallet.facade.WalletFacade;
import com.auction.system.time.ServerTimeCompensationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Component
public class AuctionScheduler {

    private static final Logger log = LoggerFactory.getLogger(AuctionScheduler.class);

    private final AuctionRepository auctionRepository;
    private final ItemRepository itemRepository;
    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final NotificationFacade notificationFacade;
    private final AuditLogFacade auditLogFacade;

    /**
     * Self-proxy để các lời gọi nội bộ (processExpiredAuctions/processScheduledAuctions
     * -> closeSingleAuction/activateSingleAuction) đi qua Spring AOP, nhờ đó
     * @Transactional và PESSIMISTIC_WRITE mới có hiệu lực.
     */
    @Autowired
    @Lazy
    private AuctionScheduler self;

    @Autowired(required = false)
    private WalletFacade walletFacade;

    @Autowired(required = false)
    private ProxyBidRepository proxyBidRepository;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    /** Chặn scheduler quét/đóng phiên trước khi bước cộng bù thời gian downtime hoàn tất. */
    @Autowired(required = false)
    private ServerTimeCompensationService timeCompensationService;

    private boolean startupTimeReady() {
        return timeCompensationService == null || timeCompensationService.isStartupCompensationCompleted();
    }

    private void releaseFrozenExcess(Long buyerId, Long auctionId, long frozenAmount, long keepAmount) {
        long excess = frozenAmount - keepAmount;
        if (walletFacade != null && buyerId != null && excess > 0) {
            walletFacade.unfreezeFunds(buyerId, excess, "AUCTION_CLOSE_RELEASE_" + auctionId + "_" + System.nanoTime());
        }
    }

    private void releaseFrozenAll(Long buyerId, Long auctionId, long amount) {
        if (walletFacade != null && buyerId != null && amount > 0) {
            walletFacade.unfreezeFunds(buyerId, amount, "AUCTION_RELEASE_" + auctionId + "_" + System.nanoTime());
        }
    }

    private long topProxyFrozen(Long auctionId, Long bidderId) {
        if (proxyBidRepository == null) return 0L;
        return proxyBidRepository.findTopByAuctionIdOrderByMaxAmountDescCreatedAtAsc(auctionId)
                .filter(p -> bidderId == null || p.getBidderId().equals(bidderId))
                .map(ProxyBid::getMaxAmount)
                .orElse(0L);
    }

    private AuctionScheduler transactionalSelf() {
        return self != null ? self : this;
    }

    public AuctionScheduler(
            AuctionRepository auctionRepository,
            ItemRepository itemRepository,
            OrderService orderService,
            NotificationFacade notificationFacade,
            AuditLogFacade auditLogFacade) {
        this(auctionRepository, itemRepository, null, orderService, notificationFacade, auditLogFacade);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AuctionScheduler(
            AuctionRepository auctionRepository,
            ItemRepository itemRepository,
            OrderRepository orderRepository,
            OrderService orderService,
            NotificationFacade notificationFacade,
            AuditLogFacade auditLogFacade) {
        this.auctionRepository = auctionRepository;
        this.itemRepository = itemRepository;
        this.orderRepository = orderRepository;
        this.orderService = orderService;
        this.notificationFacade = notificationFacade;
        this.auditLogFacade = auditLogFacade;
    }

    @Scheduled(fixedDelay = 5000)
    public void processExpiredAuctions() {
        if (!startupTimeReady()) return;
        LocalDateTime now = LocalDateTime.now();
        List<Auction> expired = auctionRepository.findExpiredActiveAuctions(now);
        for (Auction a : expired) {
            try {
                transactionalSelf().closeSingleAuction(a.getId(), now);
            } catch (Exception e) {
                log.error("Lỗi khi tự động kết thúc phiên đấu giá #{}: {}", a.getId(), e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelay = 10000)
    public void processExpiredOrders() {
        if (!startupTimeReady()) return;
        if (orderRepository == null) return;
        LocalDateTime now = LocalDateTime.now();
        List<Order> expiredOrders = orderRepository.findByStatusAndPaymentDeadlineBefore(OrderStatus.AWAITING_PAYMENT, now);
        for (Order o : expiredOrders) {
            try {
                orderService.cancelUnpaidOrder(o.getId());
                log.info("Đơn hàng #{} đã quá hạn thanh toán 72h. Huỷ đơn và phạt strike.", o.getId());
            } catch (Exception e) {
                log.error("Lỗi khi huỷ đơn quá hạn #{}: {}", o.getId(), e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelay = 60000)
    public void processAutoConfirmOrders() {
        if (!startupTimeReady()) return;
        if (orderRepository == null) return;
        LocalDateTime cutoff = LocalDateTime.now().minusDays(7);
        List<Order> shippedOrders = new java.util.ArrayList<>(
                orderRepository.findByStatusAndShippedAtBefore(OrderStatus.SHIPPED, cutoff));
        shippedOrders.addAll(orderRepository.findByStatusAndShippedAtBefore(OrderStatus.DELIVERED, cutoff));
        for (Order o : shippedOrders) {
            try {
                orderService.confirmReceived(o.getId(), o.getBuyerId());
                log.info("Đơn hàng #{} đã quá 7 ngày ở trạng thái {}. Tự động xác nhận nhận hàng và giải ngân.", o.getId(), o.getStatus());
            } catch (Exception e) {
                log.error("Lỗi khi tự động xác nhận nhận hàng cho đơn #{}: {}", o.getId(), e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelay = 10000)
    public void processScheduledAuctions() {
        if (!startupTimeReady()) return;
        LocalDateTime now = LocalDateTime.now();
        List<Auction> dueScheduled = auctionRepository.findDueScheduledAuctions(now);
        for (Auction a : dueScheduled) {
            try {
                transactionalSelf().activateSingleAuction(a.getId(), now);
            } catch (Exception e) {
                log.error("Lỗi khi tự động kích hoạt phiên đấu giá #{}: {}", a.getId(), e.getMessage());
            }
        }
    }

    @Transactional
    public void closeSingleAuction(Long auctionId, LocalDateTime now) {
        Auction auction = auctionRepository.findByIdForUpdate(auctionId).orElse(null);
        if (auction == null || auction.getStatus() != AuctionStatus.ACTIVE || auction.getEndTime().isAfter(now)) {
            return;
        }

        Item item = itemRepository.findById(auction.getItemId()).orElse(null);
        String itemTitle = (item != null) ? item.getTitle() : ("#" + auction.getItemId());
        Long sellerId = (item != null) ? item.getSellerId() : 0L;

        boolean isSold = auction.getBidCount() > 0
                && auction.getHighestBidderId() != null
                && (auction.getReservePrice() == null || auction.isReserveMet());

        if (isSold) {
            auction.setStatus(AuctionStatus.ENDED_SOLD);
            auctionRepository.save(auction);

            Order order = orderService.createOrder(
                    auction.getId(),
                    auction.getHighestBidderId(),
                    sellerId,
                    PurchaseType.AUCTION_WIN,
                    auction.getCurrentPrice(),
                    0L
            );

            // Giữ đúng số tiền giá chốt đơn trong tài khoản đóng băng, hoàn phần dư (nếu có)
            long frozen = topProxyFrozen(auction.getId(), auction.getHighestBidderId());
            releaseFrozenExcess(auction.getHighestBidderId(), auction.getId(), frozen, auction.getCurrentPrice());

            // Notify winner
            notificationFacade.sendNotification(
                    auction.getHighestBidderId(),
                    "AUCTION_WON",
                    "Chúc mừng! Bạn đã thắng đấu giá",
                    "Bạn đã thắng đấu giá sản phẩm '" + itemTitle + "' với mức giá "
                            + MoneyUtil.formatVnd(auction.getCurrentPrice())
                            + ". Admin sẽ ấn định phí vận chuyển trên đơn hàng #" + order.getId()
                            + " để bạn chuyển tổng (Tiền hàng + Phí vận chuyển) qua Admin bảo chứng.",
                    "/orders/" + order.getId()
            );

            // Notify seller
            notificationFacade.sendNotification(
                    sellerId,
                    "ITEM_SOLD",
                    "Phiên đấu giá đã có người thắng!",
                    "Sản phẩm '" + itemTitle + "' đã chốt kết quả thắng đấu giá ở mức "
                            + MoneyUtil.formatVnd(auction.getCurrentPrice())
                            + ". Admin sẽ ấn định phí vận chuyển và thông báo ngay khi người mua chuyển tiền hàng + phí vận chuyển cho Admin.",
                    "/orders/" + order.getId()
            );

            auditLogFacade.log("AUCTION_ENDED_SOLD", auction.getHighestBidderId(), "Auction", auction.getId(),
                    "Phiên đấu giá kết thúc có người thắng: Giá " + auction.getCurrentPrice());

            if (cacheInvalidator != null) cacheInvalidator.evictAuctionCaches();
            log.info("Phiên đấu giá #{} đã kết thúc có người thắng. Đơn hàng #{} đã được tạo.", auction.getId(), order.getId());
        } else {
            // Hoàn tiền đóng băng cho người đặt giá cao nhất khi không đạt giá sàn / không bán được
            Long topBidderId = auction.getHighestBidderId();
            long frozen = topProxyFrozen(auction.getId(), topBidderId);
            releaseFrozenAll(topBidderId, auction.getId(), frozen);

            auction.setStatus(AuctionStatus.ENDED_UNSOLD);
            auctionRepository.save(auction);

            notificationFacade.sendNotification(
                    sellerId,
                    "AUCTION_UNSOLD",
                    "Phiên đấu giá kết thúc không người mua",
                    "Sản phẩm '" + itemTitle + "' kết thúc nhưng không có người mua hoặc chưa đạt mức giá sàn.",
                    "/auctions/" + auction.getId()
            );

            auditLogFacade.log("AUCTION_ENDED_UNSOLD", sellerId, "Auction", auction.getId(),
                    "Phiên đấu giá kết thúc không bán được (không có bid hoặc không đạt giá sàn)");

            if (cacheInvalidator != null) cacheInvalidator.evictAuctionCaches();
            log.info("Phiên đấu giá #{} đã kết thúc mà không bán được.", auction.getId());
        }
    }

    @Transactional
    public void activateSingleAuction(Long auctionId, LocalDateTime now) {
        Auction auction = auctionRepository.findByIdForUpdate(auctionId).orElse(null);
        if (auction == null || auction.getStatus() != AuctionStatus.SCHEDULED || auction.getStartTime().isAfter(now)) {
            return;
        }

        auction.setStatus(AuctionStatus.ACTIVE);
        auctionRepository.save(auction);

        // Tác vụ hệ thống không gắn với người dùng nào -> user_id NULL (tránh vi phạm FK users(id))
        auditLogFacade.log("AUCTION_ACTIVATED", null, "Auction", auction.getId(),
                "Phiên đấu giá đã đến giờ bắt đầu và chuyển sang ACTIVE");

        if (cacheInvalidator != null) cacheInvalidator.evictAuctionCaches();
        log.info("Phiên đấu giá #{} đã chuyển sang ACTIVE.", auction.getId());
    }
}

