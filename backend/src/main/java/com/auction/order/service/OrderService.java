package com.auction.order.service;

import com.auction.auction.entity.Auction;
import com.auction.auction.entity.AuctionStatus;
import com.auction.auction.repository.AuctionRepository;
import com.auction.audit.facade.AuditLogFacade;
import com.auction.catalog.entity.Item;
import com.auction.catalog.repository.ItemRepository;
import com.auction.common.util.MoneyUtil;
import com.auction.notification.facade.NotificationFacade;
import com.auction.order.dto.OrderResponseDto;
import com.auction.order.entity.Order;
import com.auction.order.entity.OrderStatus;
import com.auction.order.entity.PurchaseType;
import com.auction.order.repository.OrderRepository;
import com.auction.user.entity.User;
import com.auction.user.repository.UserRepository;
import com.auction.user.service.UserService;
import com.auction.wallet.facade.WalletFacade;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final AuctionRepository auctionRepository;
    private final ItemRepository itemRepository;
    private final UserRepository userRepository;
    private final WalletFacade walletFacade;
    private final UserService userService;
    private final NotificationFacade notificationFacade;
    private final AuditLogFacade auditLogFacade;
    private com.auction.catalog.repository.ItemImageRepository itemImageRepository;
    private com.auction.system.facade.SystemConfigFacade systemConfigFacade;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.auction.common.config.CacheInvalidator cacheInvalidator;

    public OrderService(OrderRepository orderRepository) {
        this(orderRepository, null, null, null, null, null, null, null);
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setItemImageRepository(com.auction.catalog.repository.ItemImageRepository itemImageRepository) {
        this.itemImageRepository = itemImageRepository;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSystemConfigFacade(com.auction.system.facade.SystemConfigFacade systemConfigFacade) {
        this.systemConfigFacade = systemConfigFacade;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public OrderService(
            OrderRepository orderRepository,
            AuctionRepository auctionRepository,
            ItemRepository itemRepository,
            UserRepository userRepository,
            WalletFacade walletFacade,
            UserService userService,
            NotificationFacade notificationFacade,
            AuditLogFacade auditLogFacade) {
        this.orderRepository = orderRepository;
        this.auctionRepository = auctionRepository;
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
        this.walletFacade = walletFacade;
        this.userService = userService;
        this.notificationFacade = notificationFacade;
        this.auditLogFacade = auditLogFacade;
    }

    @Transactional
    public Order createOrder(Long auctionId, Long buyerId, Long sellerId, PurchaseType purchaseType, long finalPrice, long shippingFee) {
        Order order = new Order();
        order.setAuctionId(auctionId);
        order.setBuyerId(buyerId);
        order.setSellerId(sellerId);
        order.setPurchaseType(purchaseType);
        order.setFinalPrice(finalPrice);
        order.setShippingFee(0L);
        order.setShippingFeeConfirmed(false);
        order.setTotalAmount(finalPrice);
        int platformFeePercent = (systemConfigFacade != null)
                ? systemConfigFacade.getPlatformFeePercent()
                : 5;
        order.setPlatformFeePercent(platformFeePercent);
        if (userRepository != null && buyerId != null) {
            userRepository.findById(buyerId).ifPresent(buyer -> {
                if (buyer.getShippingAddress() != null && !buyer.getShippingAddress().isBlank()) {
                    order.setShippingAddress(buyer.getShippingAddress().trim());
                }
            });
        }
        order.setStatus(OrderStatus.AWAITING_PAYMENT);
        int deadlineHours = (systemConfigFacade != null) ? systemConfigFacade.getPaymentDeadlineHours() : 72;
        order.setPaymentDeadline(LocalDateTime.now().plusHours(deadlineHours));
        Order saved = orderRepository.save(order);

        if (userRepository != null && notificationFacade != null) {
            for (User u : userRepository.findAll()) {
                if (u.getRole() == com.auction.user.entity.UserRole.ROLE_ADMIN) {
                    notificationFacade.sendNotification(
                            u.getId(),
                            "GENERAL",
                            "Đơn hàng mới #" + saved.getId() + " chờ ấn định phí vận chuyển",
                            "Phiên đấu giá #" + auctionId + " đã chốt người thắng (Giá hàng: " + MoneyUtil.formatVnd(finalPrice)
                                    + "). Vui lòng ấn định Phí vận chuyển và thông báo cho Người bán & Người mua.",
                            "/orders/" + saved.getId()
                    );
                }
            }
        }
        return saved;
    }

    @Transactional
    public Order updateShippingAddressByBuyer(Long orderId, Long buyerId, String shippingAddress) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));
        if (!order.getBuyerId().equals(buyerId)) {
            throw new IllegalArgumentException("Bạn không phải người mua của đơn hàng này.");
        }
        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            throw new IllegalStateException("Chỉ có thể cập nhật địa chỉ giao hàng trước khi thanh toán.");
        }
        if (shippingAddress == null || shippingAddress.trim().isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập địa chỉ nhận hàng cụ thể.");
        }
        order.setShippingAddress(shippingAddress.trim());
        Order saved = orderRepository.save(order);
        if (auditLogFacade != null) {
            auditLogFacade.log("ORDER_ADDRESS_UPDATED", buyerId, "Order", saved.getId(),
                    "Người mua cập nhật địa chỉ nhận hàng: " + saved.getShippingAddress());
        }
        return saved;
    }

    @Transactional
    public Order setShippingFeeByAdmin(Long orderId, Long adminId, long shippingFee) {
        if (shippingFee < 0) {
            throw new IllegalArgumentException("Phí vận chuyển không được âm.");
        }
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));
        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            throw new IllegalStateException("Chỉ có thể ấn định phí vận chuyển khi đơn hàng đang ở trạng thái chờ thanh toán.");
        }

        boolean wasConfirmed = order.isShippingFeeConfirmed();
        order.setShippingFee(shippingFee);
        order.setTotalAmount(order.getFinalPrice() + shippingFee);
        order.setShippingFeeConfirmed(true);
        if (!wasConfirmed) {
            int deadlineHours = (systemConfigFacade != null) ? systemConfigFacade.getPaymentDeadlineHours() : 72;
            order.setPaymentDeadline(LocalDateTime.now().plusHours(deadlineHours));
        }
        Order saved = orderRepository.save(order);

        Auction auction = (auctionRepository != null) ? auctionRepository.findById(order.getAuctionId()).orElse(null) : null;
        Item item = (auction != null && itemRepository != null) ? itemRepository.findById(auction.getItemId()).orElse(null) : null;
        String itemTitle = (item != null) ? item.getTitle() : ("Phiên #" + order.getAuctionId());

        if (notificationFacade != null) {
            notificationFacade.sendNotification(
                    order.getSellerId(),
                    "ITEM_SOLD",
                    "[Admin] Thông báo kết quả đấu giá & Phí vận chuyển đơn #" + saved.getId(),
                    "Mặt hàng '" + itemTitle + "' đã có người thắng với giá " + MoneyUtil.formatVnd(saved.getFinalPrice())
                            + ". Admin đã ấn định phí vận chuyển là " + MoneyUtil.formatVnd(shippingFee)
                            + ". Khi người mua chuyển tổng tiền (" + MoneyUtil.formatVnd(saved.getTotalAmount())
                            + ") cho Admin giữ bảo chứng, bạn sẽ được báo gửi hàng và nhận gộp cả tiền hàng cùng phí vận chuyển.",
                    "/orders/" + saved.getId()
            );

            notificationFacade.sendNotification(
                    order.getBuyerId(),
                    "AUCTION_WON",
                    "[Admin] Đã chốt phí vận chuyển đơn hàng #" + saved.getId(),
                    "Admin đã xác nhận phí vận chuyển cho mặt hàng '" + itemTitle + "' là " + MoneyUtil.formatVnd(shippingFee)
                            + ". Tổng số tiền bạn cần chuyển cho Admin bảo chứng là " + MoneyUtil.formatVnd(saved.getTotalAmount())
                            + " (gồm Tiền hàng " + MoneyUtil.formatVnd(saved.getFinalPrice()) + " + Phí vận chuyển " + MoneyUtil.formatVnd(shippingFee) + ").",
                    "/orders/" + saved.getId()
            );
        }

        if (auditLogFacade != null) {
            auditLogFacade.log("ADMIN_SET_SHIPPING_FEE", adminId, "Order", saved.getId(),
                    "Admin ấn định phí vận chuyển " + shippingFee + " VNĐ cho đơn #" + saved.getId() + " (Tổng: " + saved.getTotalAmount() + ")");
        }
        return saved;
    }

    @Transactional
    public Order checkoutAndPay(Long orderId, Long buyerId, String shippingAddress) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));

        if (!order.getBuyerId().equals(buyerId)) {
            throw new IllegalArgumentException("Bạn không phải người mua của đơn hàng này.");
        }

        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            throw new IllegalStateException("Đơn hàng không ở trạng thái chờ thanh toán (Hiện tại: " + order.getStatus() + ").");
        }

        if (LocalDateTime.now().isAfter(order.getPaymentDeadline())) {
            throw new IllegalStateException("Đơn hàng đã quá hạn thanh toán.");
        }

        if (!order.isShippingFeeConfirmed()) {
            throw new IllegalStateException("Đơn hàng đang chờ Admin ấn định phí vận chuyển trước khi thanh toán.");
        }

        if (shippingAddress == null || shippingAddress.trim().isBlank()) {
            throw new IllegalArgumentException("Vui lòng cung cấp địa chỉ nhận hàng.");
        }

        // Gỡ khoản đóng băng tiền hàng của cả đơn thắng đấu giá và đơn Mua Ngay
        // (cả hai đều đã đóng băng finalPrice khi bid / mua ngay), rồi mới trừ tổng tiền hàng + phí ship.
        walletFacade.unfreezeFunds(buyerId, order.getFinalPrice(), "PAY_RELEASE_" + order.getId());
        // Deduct (finalPrice + shippingFee) from buyer wallet into Admin Escrow custody
        String idempotencyKey = "ORDER_PAY_" + order.getId();
        walletFacade.payOrder(buyerId, order.getId(), order.getTotalAmount(), idempotencyKey);

        order.setShippingAddress(shippingAddress.trim());
        order.setStatus(OrderStatus.PAID);
        Order updated = orderRepository.save(order);

        // Admin system notifies seller that buyer transferred item price + shipping fee to Admin
        notificationFacade.sendNotification(order.getSellerId(), "ORDER_PAID",
                "[Admin] Đã nhận tiền hàng + phí vận chuyển đơn #" + order.getId(),
                "Người mua đã chuyển đủ " + MoneyUtil.formatVnd(order.getTotalAmount())
                        + " (gồm Tiền hàng: " + MoneyUtil.formatVnd(order.getFinalPrice())
                        + " + Phí vận chuyển: " + MoneyUtil.formatVnd(order.getShippingFee())
                        + ") cho Admin giữ bảo chứng. Vui lòng gửi hàng tới địa chỉ: " + shippingAddress.trim()
                        + " để nhận giải ngân gộp cả tiền hàng và tiền vận chuyển.",
                "/orders/" + order.getId());

        if (userRepository != null) {
            for (User u : userRepository.findAll()) {
                if (u.getRole() == com.auction.user.entity.UserRole.ROLE_ADMIN) {
                    notificationFacade.sendNotification(u.getId(), "ORDER_PAID",
                            "Đã nhận tiền bảo chứng đơn #" + order.getId(),
                            "Người mua đã chuyển " + MoneyUtil.formatVnd(order.getTotalAmount())
                                    + " (Tiền hàng + Phí vận chuyển) vào quỹ bảo chứng Admin.",
                            "/orders/" + order.getId());
                }
            }
        }

        auditLogFacade.log("ORDER_PAID", buyerId, "Order", order.getId(),
                "Người mua chuyển tổng tiền (tiền hàng + phí ship) cho Admin bảo chứng: " + order.getTotalAmount());

        return updated;
    }

    @Transactional
    public Order shipOrder(Long orderId, Long sellerId, String trackingNumber) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));

        if (!order.getSellerId().equals(sellerId)) {
            throw new IllegalArgumentException("Bạn không phải người bán của đơn hàng này.");
        }

        if (order.getStatus() != OrderStatus.PAID) {
            throw new IllegalStateException("Chỉ có thể giao hàng cho đơn đã thanh toán.");
        }

        if (userRepository != null) {
            User buyer = userRepository.findById(order.getBuyerId()).orElse(null);
            if (buyer != null && buyer.getStatus() == com.auction.user.entity.UserStatus.BANNED) {
                throw new IllegalStateException(
                        "Người mua đang bị khóa tài khoản. Đơn hàng tạm dừng giao để Admin rà soát trước khi tiếp tục hoặc hoàn tiền.");
            }
        }

        if (trackingNumber == null || trackingNumber.trim().isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập mã vận đơn.");
        }

        order.setTrackingNumber(trackingNumber.trim());
        order.setStatus(OrderStatus.SHIPPED);
        order.setShippedAt(LocalDateTime.now());
        Order updated = orderRepository.save(order);

        // Notify buyer
        notificationFacade.sendNotification(order.getBuyerId(), "GENERAL", "Đơn hàng đã được gửi đi",
                "Người bán đã gửi đơn hàng #" + order.getId() + " đi. Mã vận đơn: " + trackingNumber,
                "/orders/" + order.getId());

        auditLogFacade.log("ORDER_SHIPPED", sellerId, "Order", order.getId(),
                "Người bán xác nhận đã gửi hàng, mã vận đơn: " + trackingNumber);

        return updated;
    }

    /**
     * SHIPPED -> DELIVERED: Người bán xác nhận đơn hàng đang trên đường giao tới người mua.
     */
    @Transactional
    public Order markOrderDelivered(Long orderId, Long sellerId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));

        if (!order.getSellerId().equals(sellerId)) {
            throw new IllegalArgumentException("Bạn không phải người bán của đơn hàng này.");
        }

        if (order.getStatus() != OrderStatus.SHIPPED) {
            throw new IllegalStateException("Chỉ có thể cập nhật trạng thái đang giao hàng khi đơn hàng đã được gửi đi (SHIPPED).");
        }

        order.setStatus(OrderStatus.DELIVERED);
        Order updated = orderRepository.save(order);

        notificationFacade.sendNotification(order.getBuyerId(), "GENERAL", "Đơn hàng đang trên đường giao",
                "Đơn hàng #" + order.getId() + " đang trên đường giao tới bạn. Vui lòng xác nhận khi nhận hàng thành công.",
                "/orders/" + order.getId());

        auditLogFacade.log("ORDER_DELIVERED", sellerId, "Order", order.getId(),
                "Đơn hàng #" + order.getId() + " đang trên đường giao tới người mua");

        return updated;
    }

    @Transactional
    public Order confirmReceived(Long orderId, Long buyerId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));

        if (!order.getBuyerId().equals(buyerId)) {
            throw new IllegalArgumentException("Bạn không phải người mua của đơn hàng này.");
        }

        if (order.getStatus() != OrderStatus.DELIVERED) {
            throw new IllegalStateException("Chỉ có thể xác nhận nhận hàng khi đơn hàng đang ở trạng thái DELIVERED (đang giao).");
        }

        order.setStatus(OrderStatus.COMPLETED);
        Order updated = orderRepository.save(order);

        // Payout to seller: dùng snapshot phí sàn đã chốt trên đơn hàng, không đọc cấu hình hiện tại.
        // Seller nhận (100% - fee%) finalPrice + 100% shippingFee.
        int feePctDisplay;
        if (order.getPlatformFeePercent() != null) {
            feePctDisplay = order.getPlatformFeePercent();
        } else {
            // Đơn cũ chưa có snapshot: chốt theo cấu hình hiện tại rồi lưu lại.
            feePctDisplay = (systemConfigFacade != null) ? systemConfigFacade.getPlatformFeePercent() : 5;
            order.setPlatformFeePercent(feePctDisplay);
            orderRepository.save(order);
        }
        double feeRatio = feePctDisplay / 100.0;
        long netItemAmount = order.getFinalPrice() - Math.round(order.getFinalPrice() * feeRatio);
        long totalSellerPayout = netItemAmount + order.getShippingFee();
        String idempotencyKey = "PAYOUT_" + order.getId();
        walletFacade.payoutSeller(order.getSellerId(), order.getId(), order.getFinalPrice(), order.getShippingFee(), feeRatio, idempotencyKey);

        notificationFacade.sendNotification(order.getSellerId(), "GENERAL",
                "[Admin] Đã chuyển tiền hàng + phí vận chuyển đơn #" + order.getId(),
                "Đơn hàng #" + order.getId() + " đã hoàn tất! Admin đã chuyển vào ví của bạn tổng cộng "
                        + MoneyUtil.formatVnd(totalSellerPayout)
                        + " (gồm Tiền hàng sau phí sàn " + feePctDisplay + "%: " + MoneyUtil.formatVnd(netItemAmount)
                        + " + Tiền vận chuyển nhận đủ: " + MoneyUtil.formatVnd(order.getShippingFee()) + ").",
                "/wallet");

        auditLogFacade.log("ORDER_COMPLETED", buyerId, "Order", order.getId(),
                "Hoàn tất & Admin giải ngân gộp (tiền hàng + phí ship) cho người bán đơn #" + order.getId());

        return updated;
    }

    @Transactional
    public Order adminReleasePayout(Long orderId, Long adminId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));
        if (order.getStatus() != OrderStatus.SHIPPED
                && order.getStatus() != OrderStatus.DELIVERED
                && order.getStatus() != OrderStatus.PAID) {
            throw new IllegalStateException("Chỉ có thể giải ngân cho đơn hàng đã thanh toán / đã gửi / đang giao hàng.");
        }
        return confirmReceived(orderId, order.getBuyerId());
    }

    @Transactional
    public void cancelUnpaidOrder(Long orderId) {
        // Khóa user (buyer) trước rồi mới khóa đơn: cùng thứ tự với AccountBanService (user -> order)
        // để tránh deadlock khi vừa ghi gậy vừa bị Admin khóa/mở khóa tài khoản.
        Order snapshot = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));
        if (userRepository != null && snapshot.getBuyerId() != null) {
            userRepository.findByIdForUpdate(snapshot.getBuyerId());
        }
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));

        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT || !order.isShippingFeeConfirmed()) {
            return;
        }

        // Hoàn tiền đóng băng của người mua khi đơn bị hủy do quá hạn thanh toán
        // (áp dụng cho cả đơn thắng đấu giá và đơn Mua Ngay).
        walletFacade.unfreezeFunds(order.getBuyerId(), order.getFinalPrice(), "UNPAID_RELEASE_" + order.getId());
        order.setStatus(OrderStatus.CANCELLED_UNPAID);
        orderRepository.save(order);

        // Strike penalty (Day 20)
        userService.recordUnpaidStrike(order.getBuyerId());

        notificationFacade.sendNotification(order.getBuyerId(), "GENERAL", "Bị phạt vi phạm bùng hàng (Strike)",
                "Đơn hàng #" + order.getId() + " đã bị huỷ do quá hạn 72 giờ không thanh toán. Khoản tiền đóng băng của bạn đã được hoàn trả vào ví khả dụng. Tài khoản của bạn bị phạt 1 điểm gậy vi phạm bùng hàng.",
                "/orders/" + order.getId());

        notificationFacade.sendNotification(order.getSellerId(), "GENERAL", "Đơn hàng bị huỷ do người mua không thanh toán",
                "Đơn hàng #" + order.getId() + " đã bị huỷ do người mua quá hạn thanh toán. Bạn có thể mở bán lại (Relist) sản phẩm bất cứ lúc nào.",
                "/orders/" + order.getId());

        auditLogFacade.log("ORDER_CANCELLED_UNPAID", order.getBuyerId(), "Order", order.getId(),
                "Huỷ đơn hàng do quá hạn thanh toán 72h. Phạt 1 strike cho buyer #" + order.getBuyerId());
    }

    /**
     * Mở bán lại phiên đấu giá (Relist - Day 20 / BR-16)
     */
    @Transactional
    public Auction relistAuction(Long auctionId, Long sellerId) {
        Auction snapshot = auctionRepository.findById(auctionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phiên đấu giá: " + auctionId));

        // Khóa sản phẩm trước rồi khóa phiên cũ: cùng thứ tự với luồng tạo phiên / duyệt phiên
        // để hai request relist đồng thời không thể cùng tạo 2 phiên mới.
        Item item = itemRepository.findByIdForUpdate(snapshot.getItemId())
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy sản phẩm"));

        if (!item.getSellerId().equals(sellerId)) {
            throw new IllegalArgumentException("Bạn không có quyền đăng lại sản phẩm này.");
        }

        Auction oldAuction = auctionRepository.findByIdForUpdate(auctionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phiên đấu giá: " + auctionId));
        validateRelistAllowed(oldAuction, item);

        // Tạo phiên mới từ sản phẩm cũ
        Auction newAuction = new Auction();
        newAuction.setItemId(item.getId());
        newAuction.setStartingPrice(oldAuction.getStartingPrice());
        newAuction.setStepPrice(MoneyUtil.calculateBidIncrement(oldAuction.getStartingPrice()));
        newAuction.setReservePrice(oldAuction.getReservePrice());
        newAuction.setBuyItNowPrice(oldAuction.getBuyItNowPrice());
        newAuction.setShippingFee(oldAuction.getShippingFee());
        newAuction.setCurrentPrice(oldAuction.getStartingPrice());
        newAuction.setBidCount(0);
        newAuction.setReserveMet(false);
        newAuction.setStartTime(LocalDateTime.now());
        newAuction.setEndTime(LocalDateTime.now().plusDays(3));
        newAuction.setStatus(AuctionStatus.ACTIVE);

        Auction saved = auctionRepository.save(newAuction);
        if (cacheInvalidator != null) cacheInvalidator.evictAuctionCaches();
        auditLogFacade.log("AUCTION_RELISTED", sellerId, "Auction", saved.getId(),
                "Người bán #" + sellerId + " mở bán lại món hàng #" + item.getId() + " từ phiên cũ #" + auctionId);

        return saved;
    }

    @Transactional
    public Auction relistAuctionForApproval(Long auctionId, Long sellerId) {
        Auction snapshot = auctionRepository.findById(auctionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phiên đấu giá: " + auctionId));

        Item item = itemRepository.findByIdForUpdate(snapshot.getItemId())
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy sản phẩm"));

        if (!item.getSellerId().equals(sellerId)) {
            throw new IllegalArgumentException("Bạn không có quyền đăng lại sản phẩm này.");
        }

        Auction oldAuction = auctionRepository.findByIdForUpdate(auctionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phiên đấu giá: " + auctionId));
        validateRelistAllowed(oldAuction, item);

        Auction newAuction = new Auction();
        newAuction.setItemId(item.getId());
        newAuction.setStartingPrice(oldAuction.getStartingPrice());
        newAuction.setStepPrice(MoneyUtil.calculateBidIncrement(oldAuction.getStartingPrice()));
        newAuction.setReservePrice(oldAuction.getReservePrice());
        newAuction.setBuyItNowPrice(oldAuction.getBuyItNowPrice());
        newAuction.setShippingFee(oldAuction.getShippingFee());
        newAuction.setCurrentPrice(oldAuction.getStartingPrice());
        newAuction.setBidCount(0);
        newAuction.setReserveMet(false);
        newAuction.setStartTime(LocalDateTime.now());
        newAuction.setEndTime(LocalDateTime.now().plusDays(1));
        newAuction.setStatus(AuctionStatus.PENDING_APPROVAL);

        Auction saved = auctionRepository.save(newAuction);
        for (User u : userRepository.findAll()) {
            if (u.getRole() == com.auction.user.entity.UserRole.ROLE_ADMIN) {
                notificationFacade.sendNotification(u.getId(), "GENERAL",
                        "Yêu cầu duyệt mở bán lại (Relist) #" + saved.getId(),
                        "Mặt hàng '" + item.getTitle() + "' được gửi yêu cầu mở bán lại chờ Admin xếp lịch.",
                        "/admin#pending");
            }
        }
        auditLogFacade.log("AUCTION_RELIST_SUBMITTED", sellerId, "Auction", saved.getId(),
                "Người bán #" + sellerId + " gửi yêu cầu duyệt mở bán lại món #" + item.getId());
        return saved;
    }

    private void validateRelistAllowed(Auction oldAuction, Item item) {
        AuctionStatus status = oldAuction.getStatus();
        boolean validStatus = (status == AuctionStatus.ENDED_UNSOLD || status == AuctionStatus.CANCELED);
        if (!validStatus && status == AuctionStatus.ENDED_SOLD) {
            validStatus = orderRepository.findByAuctionId(oldAuction.getId())
                    .map(o -> o.getStatus() == OrderStatus.CANCELLED_UNPAID
                            || o.getStatus() == OrderStatus.REFUNDED)
                    .orElse(false);
        }
        if (!validStatus) {
            throw new IllegalStateException("Chỉ có thể mở bán lại phiên đấu giá đã kết thúc không bán được, đã hủy, hoặc đơn hàng bị hủy do quá hạn thanh toán.");
        }

        List<Auction> existing = auctionRepository.findByItemIdOrderByCreatedAtDesc(item.getId());
        boolean hasActive = existing.stream().anyMatch(a ->
                a.getStatus() == AuctionStatus.ACTIVE
                        || a.getStatus() == AuctionStatus.SCHEDULED
                        || a.getStatus() == AuctionStatus.PENDING_APPROVAL);
        if (hasActive) {
            throw new IllegalStateException("Sản phẩm này đang chờ Admin duyệt hoặc đang có phiên đấu giá diễn ra / đã lên lịch.");
        }
    }

    @Transactional(readOnly = true)
    public OrderResponseDto getOrderDetail(Long orderId, Long currentUserId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng: " + orderId));

        Auction auction = auctionRepository.findById(order.getAuctionId()).orElse(null);
        Item item = (auction != null) ? itemRepository.findById(auction.getItemId()).orElse(null) : null;
        User buyer = userRepository.findById(order.getBuyerId()).orElse(null);
        User seller = userRepository.findById(order.getSellerId()).orElse(null);

        OrderResponseDto dto = new OrderResponseDto();
        dto.setId(order.getId());
        dto.setAuctionId(order.getAuctionId());
        dto.setItemId(item != null ? item.getId() : null);
        dto.setItemTitle(item != null ? item.getTitle() : ("Phiên #" + order.getAuctionId()));
        if (item != null) {
            List<String> extraImgs = (itemImageRepository != null)
                    ? itemImageRepository.findByItemIdOrderByDisplayOrderAsc(item.getId())
                            .stream().map(com.auction.catalog.entity.ItemImage::getImageUrl).toList()
                    : List.of();
            dto.setItemImageUrl(com.auction.catalog.dto.ItemResponseDto.resolvePrimaryImage(item.getMainImageUrl(), extraImgs));
        }

        dto.setBuyerId(order.getBuyerId());
        dto.setBuyerUsername(buyer != null ? buyer.getUsername() : "buyer");
        dto.setSellerId(order.getSellerId());
        dto.setSellerUsername(seller != null ? seller.getUsername() : "seller");

        dto.setPurchaseType(order.getPurchaseType());
        int platformFeePercent = (order.getPlatformFeePercent() != null)
                ? order.getPlatformFeePercent()
                : ((systemConfigFacade != null) ? systemConfigFacade.getPlatformFeePercent() : 5);
        dto.setPlatformFeePercent(platformFeePercent);
        dto.setFinalPrice(order.getFinalPrice());
        dto.setShippingFee(order.getShippingFee());
        dto.setShippingFeeConfirmed(order.isShippingFeeConfirmed());
        dto.setTotalAmount(order.getTotalAmount());
        String resolvedAddr = order.getShippingAddress();
        if ((resolvedAddr == null || resolvedAddr.isBlank()) && buyer != null && buyer.getShippingAddress() != null) {
            resolvedAddr = buyer.getShippingAddress();
        }
        dto.setShippingAddress(resolvedAddr);
        dto.setTrackingNumber(order.getTrackingNumber());
        dto.setStatus(order.getStatus());
        dto.setPaymentDeadline(order.getPaymentDeadline());
        dto.setCreatedAt(order.getCreatedAt());

        boolean isBuyer = currentUserId != null && currentUserId.equals(order.getBuyerId());
        boolean isSeller = currentUserId != null && currentUserId.equals(order.getSellerId());
        dto.setBuyer(isBuyer);
        dto.setSeller(isSeller);

        dto.setCanPay(isBuyer
                && order.getStatus() == OrderStatus.AWAITING_PAYMENT
                && order.isShippingFeeConfirmed()
                && LocalDateTime.now().isBefore(order.getPaymentDeadline()));
        dto.setCanShip(isSeller && order.getStatus() == OrderStatus.PAID);
        dto.setCanMarkDelivered(isSeller && order.getStatus() == OrderStatus.SHIPPED);
        dto.setCanConfirmReceived(isBuyer && order.getStatus() == OrderStatus.DELIVERED);
        dto.setCanReview(order.getStatus() == OrderStatus.COMPLETED);

        return dto;
    }

    @Transactional(readOnly = true)
    public List<OrderResponseDto> getMyPurchases(Long buyerId) {
        List<Order> orders = orderRepository.findByBuyerIdOrderByCreatedAtDesc(buyerId);
        List<OrderResponseDto> result = new ArrayList<>();
        for (Order o : orders) {
            result.add(getOrderDetail(o.getId(), buyerId));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<OrderResponseDto> getMySales(Long sellerId) {
        List<Order> orders = orderRepository.findBySellerIdOrderByCreatedAtDesc(sellerId);
        List<OrderResponseDto> result = new ArrayList<>();
        for (Order o : orders) {
            result.add(getOrderDetail(o.getId(), sellerId));
        }
        return result;
    }
}
