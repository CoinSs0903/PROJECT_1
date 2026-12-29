package com.auction.user.service;

import com.auction.auction.entity.Auction;
import com.auction.auction.entity.AuctionStatus;
import com.auction.auction.repository.AuctionRepository;
import com.auction.audit.facade.AuditLogFacade;
import com.auction.bidding.entity.ProxyBid;
import com.auction.bidding.repository.BidRepository;
import com.auction.bidding.repository.ProxyBidRepository;
import com.auction.catalog.entity.Item;
import com.auction.catalog.repository.ItemRepository;
import com.auction.common.config.CacheInvalidator;
import com.auction.notification.facade.NotificationFacade;
import com.auction.order.entity.Order;
import com.auction.order.entity.OrderStatus;
import com.auction.order.entity.PurchaseType;
import com.auction.order.repository.OrderRepository;
import com.auction.user.entity.User;
import com.auction.user.entity.UserRole;
import com.auction.user.entity.UserStatus;
import com.auction.user.repository.UserRepository;
import com.auction.realtime.dto.LiveRefreshEvent;
import com.auction.wallet.facade.WalletFacade;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AccountBanServiceTest {

    private UserRepository userRepository;
    private ItemRepository itemRepository;
    private AuctionRepository auctionRepository;
    private ProxyBidRepository proxyBidRepository;
    private BidRepository bidRepository;
    private OrderRepository orderRepository;
    private WalletFacade walletFacade;
    private NotificationFacade notificationFacade;
    private AuditLogFacade auditLogFacade;
    private CacheInvalidator cacheInvalidator;
    private ApplicationEventPublisher eventPublisher;
    private AccountBanService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        itemRepository = mock(ItemRepository.class);
        auctionRepository = mock(AuctionRepository.class);
        proxyBidRepository = mock(ProxyBidRepository.class);
        bidRepository = mock(BidRepository.class);
        orderRepository = mock(OrderRepository.class);
        walletFacade = mock(WalletFacade.class);
        notificationFacade = mock(NotificationFacade.class);
        auditLogFacade = mock(AuditLogFacade.class);
        cacheInvalidator = mock(CacheInvalidator.class);
        eventPublisher = mock(ApplicationEventPublisher.class);

        service = new AccountBanService(
                userRepository,
                itemRepository,
                auctionRepository,
                proxyBidRepository,
                bidRepository,
                orderRepository,
                walletFacade,
                notificationFacade,
                auditLogFacade,
                cacheInvalidator,
                eventPublisher
        );

        when(userRepository.findAll()).thenReturn(List.of());
        when(itemRepository.findBySellerIdOrderByCreatedAtDesc(anyLong())).thenReturn(List.of());
        when(auctionRepository.findByItemIdOrderByCreatedAtDesc(anyLong())).thenReturn(List.of());
        when(proxyBidRepository.findByBidderId(anyLong())).thenReturn(List.of());
        when(proxyBidRepository.findByAuctionIdOrderByMaxAmountDesc(anyLong())).thenReturn(List.of());
        when(bidRepository.findByAuctionIdOrderByBidTimeDesc(anyLong())).thenReturn(List.of());
        when(orderRepository.findByBuyerIdOrderByCreatedAtDesc(anyLong())).thenReturn(List.of());
        when(orderRepository.findBySellerIdOrderByCreatedAtDesc(anyLong())).thenReturn(List.of());
    }

    private User makeUser(Long id, String username, UserStatus status) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setStatus(status);
        u.setRole(UserRole.ROLE_USER);
        return u;
    }

    private Auction makeAuction(Long id, Long itemId, AuctionStatus status) {
        Auction a = new Auction();
        a.setId(id);
        a.setItemId(itemId);
        a.setStartingPrice(1_000_000L);
        a.setStepPrice(100_000L);
        a.setCurrentPrice(1_000_000L);
        a.setBidCount(0);
        a.setStatus(status);
        a.setStartTime(LocalDateTime.now().minusHours(1));
        a.setEndTime(LocalDateTime.now().plusDays(1));
        return a;
    }

    private ProxyBid makeProxy(Long id, Long auctionId, Long bidderId, long maxAmount) {
        ProxyBid p = new ProxyBid();
        p.setId(id);
        p.setAuctionId(auctionId);
        p.setBidderId(bidderId);
        p.setMaxAmount(maxAmount);
        return p;
    }

    private Order makeOrder(Long id, Long buyerId, Long sellerId, OrderStatus status, long finalPrice) {
        Order o = new Order();
        o.setId(id);
        o.setBuyerId(buyerId);
        o.setSellerId(sellerId);
        o.setPurchaseType(PurchaseType.AUCTION_WIN);
        o.setFinalPrice(finalPrice);
        o.setShippingFee(0L);
        o.setTotalAmount(finalPrice);
        o.setStatus(status);
        o.setPaymentDeadline(LocalDateTime.now().plusHours(72));
        return o;
    }

    @Test
    @DisplayName("Khóa Seller: hủy phiên chờ duyệt/đã lên lịch/đang chạy và hoàn tiền đóng băng cho người dẫn đầu")
    void testBanSeller_CancelsAuctionsAndRefundsLeader() {
        User seller = makeUser(1L, "seller1", UserStatus.ACTIVE);
        when(userRepository.findByIdForUpdate(1L)).thenReturn(java.util.Optional.of(seller));

        Item item = new Item();
        item.setId(10L);
        item.setSellerId(1L);
        when(itemRepository.findBySellerIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(item));

        Auction pending = makeAuction(101L, 10L, AuctionStatus.PENDING_APPROVAL);
        Auction scheduled = makeAuction(102L, 10L, AuctionStatus.SCHEDULED);
        Auction active = makeAuction(103L, 10L, AuctionStatus.ACTIVE);
        active.setHighestBidderId(2L);
        active.setBidCount(1);
        active.setCurrentPrice(1_500_000L);
        when(auctionRepository.findByItemIdOrderByCreatedAtDesc(10L)).thenReturn(List.of(pending, scheduled, active));
        when(auctionRepository.findByIdForUpdate(101L)).thenReturn(java.util.Optional.of(pending));
        when(auctionRepository.findByIdForUpdate(102L)).thenReturn(java.util.Optional.of(scheduled));
        when(auctionRepository.findByIdForUpdate(103L)).thenReturn(java.util.Optional.of(active));

        ProxyBid leaderProxy = makeProxy(1L, 103L, 2L, 2_000_000L);
        when(proxyBidRepository.findTopByAuctionIdOrderByMaxAmountDescCreatedAtAsc(103L))
                .thenReturn(java.util.Optional.of(leaderProxy));
        when(proxyBidRepository.findByAuctionIdOrderByMaxAmountDesc(103L)).thenReturn(List.of(leaderProxy));

        service.banUser(1L, 99L);

        assertEquals(UserStatus.BANNED, seller.getStatus());
        ArgumentCaptor<LiveRefreshEvent> eventCaptor = ArgumentCaptor.forClass(LiveRefreshEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        LiveRefreshEvent published = eventCaptor.getValue();
        assertTrue(published.getBannedUserIds().contains(1L));
        assertTrue(published.getAuctionIds().contains(103L));
        assertEquals(AuctionStatus.REJECTED, pending.getStatus());
        assertEquals(AuctionStatus.CANCELED, scheduled.getStatus());
        assertEquals(AuctionStatus.CANCELED, active.getStatus());

        verify(walletFacade).unfreezeFunds(eq(2L), eq(2_000_000L), anyString());
        verify(proxyBidRepository).delete(leaderProxy);
        verify(notificationFacade).sendNotification(eq(2L), eq("GENERAL"), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("Admin đổi ACTIVE -> RESTRICTED_BIDDING: chỉ cập nhật trạng thái, không dọn phiên/đơn, phát tín hiệu refresh")
    void testChangeUserStatus_ToRestricted_OnlyUpdatesStatusAndRefreshesUser() {
        User user = makeUser(5L, "user5", UserStatus.ACTIVE);
        when(userRepository.findByIdForUpdate(5L)).thenReturn(java.util.Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        User saved = service.changeUserStatus(5L, UserStatus.RESTRICTED_BIDDING, 99L);

        assertEquals(UserStatus.RESTRICTED_BIDDING, saved.getStatus());
        verify(proxyBidRepository, never()).findByBidderId(anyLong());
        verify(itemRepository, never()).findBySellerIdOrderByCreatedAtDesc(anyLong());
        verify(auditLogFacade).log(eq("USER_RESTRICTED_BIDDING"), eq(99L), eq("User"), eq(5L), anyString());

        ArgumentCaptor<LiveRefreshEvent> eventCaptor = ArgumentCaptor.forClass(LiveRefreshEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        LiveRefreshEvent published = eventCaptor.getValue();
        assertTrue(published.getUserIds().contains(5L));
        assertTrue(published.getBannedUserIds().isEmpty());
    }

    @Test
    @DisplayName("Admin đổi sang BANNED: chạy đầy đủ quy trình khóa và phát refresh có bannedUserIds")
    void testChangeUserStatus_ToBanned_RunsBanCleanup() {
        User user = makeUser(6L, "user6", UserStatus.ACTIVE);
        when(userRepository.findByIdForUpdate(6L)).thenReturn(java.util.Optional.of(user));

        service.changeUserStatus(6L, UserStatus.BANNED, 99L);

        assertEquals(UserStatus.BANNED, user.getStatus());
        ArgumentCaptor<LiveRefreshEvent> eventCaptor = ArgumentCaptor.forClass(LiveRefreshEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertTrue(eventCaptor.getValue().getBannedUserIds().contains(6L));
        verify(auditLogFacade).log(eq("USER_BANNED"), eq(99L), eq("User"), eq(6L), anyString());
    }

    @Test
    @DisplayName("Khóa Buyer đang dẫn đầu: xóa ProxyBid, hoàn tiền đóng băng, tính lại người dẫn đầu và giá từ người thứ 2")
    void testBanBuyer_LeaderRemoved_RecalculatesLeaderAndPrice() {
        User buyer = makeUser(2L, "buyer2", UserStatus.ACTIVE);
        when(userRepository.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(buyer));

        Auction auction = makeAuction(100L, 10L, AuctionStatus.ACTIVE);
        auction.setHighestBidderId(2L);
        auction.setBidCount(3);
        auction.setCurrentPrice(5_000_000L);
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(java.util.Optional.of(auction));

        ProxyBid bannedProxy = makeProxy(1L, 100L, 2L, 5_000_000L);
        ProxyBid secondProxy = makeProxy(2L, 100L, 3L, 3_000_000L);
        ProxyBid thirdProxy = makeProxy(3L, 100L, 4L, 2_000_000L);
        when(proxyBidRepository.findByBidderId(2L)).thenReturn(List.of(bannedProxy));
        when(proxyBidRepository.findByAuctionIdAndBidderId(100L, 2L)).thenReturn(java.util.Optional.of(bannedProxy));
        when(proxyBidRepository.findByAuctionIdOrderByMaxAmountDesc(100L))
                .thenReturn(List.of(bannedProxy, secondProxy, thirdProxy));

        service.banUser(2L, 99L);

        assertEquals(UserStatus.BANNED, buyer.getStatus());
        verify(proxyBidRepository).delete(bannedProxy);
        verify(walletFacade).unfreezeFunds(eq(2L), eq(5_000_000L), anyString());
        // Người thứ 2 (3.000.000) thắng người thứ 3 (2.000.000): giá = min(3.000.000, 2.000.000 + 100.000)
        verify(walletFacade).freezeFunds(eq(3L), eq(3_000_000L), anyString());
        assertEquals(3L, auction.getHighestBidderId());
        assertEquals(2_100_000L, auction.getCurrentPrice());
        assertEquals(2, auction.getBidCount());
        verify(notificationFacade).sendNotification(eq(3L), eq("GENERAL"), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("Khóa Buyer không dẫn đầu: chỉ xóa ProxyBid, không đụng tiền hay giá hiện tại")
    void testBanBuyer_NonLeader_OnlyDeletesProxy() {
        User buyer = makeUser(2L, "buyer2", UserStatus.ACTIVE);
        when(userRepository.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(buyer));

        Auction auction = makeAuction(100L, 10L, AuctionStatus.ACTIVE);
        auction.setHighestBidderId(3L);
        auction.setBidCount(2);
        when(auctionRepository.findByIdForUpdate(100L)).thenReturn(java.util.Optional.of(auction));

        ProxyBid nonLeaderProxy = makeProxy(1L, 100L, 2L, 1_500_000L);
        when(proxyBidRepository.findByBidderId(2L)).thenReturn(List.of(nonLeaderProxy));
        when(proxyBidRepository.findByAuctionIdAndBidderId(100L, 2L)).thenReturn(java.util.Optional.of(nonLeaderProxy));

        service.banUser(2L, 99L);

        verify(proxyBidRepository).delete(nonLeaderProxy);
        verify(walletFacade, never()).unfreezeFunds(anyLong(), anyLong(), anyString());
        verify(walletFacade, never()).freezeFunds(anyLong(), anyLong(), anyString());
        assertEquals(3L, auction.getHighestBidderId());
    }

    @Test
    @DisplayName("Khóa Seller: đơn chờ thanh toán hủy không phạt strike, đơn PAID hoàn tiền, đơn SHIPPED/DISPUTED giữ nguyên")
    void testBanSeller_OrdersHandling() {
        User seller = makeUser(2L, "seller2", UserStatus.ACTIVE);
        when(userRepository.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(seller));

        Order awaiting = makeOrder(1L, 10L, 2L, OrderStatus.AWAITING_PAYMENT, 1_000_000L);
        Order paid = makeOrder(2L, 11L, 2L, OrderStatus.PAID, 2_000_000L);
        Order shipped = makeOrder(3L, 12L, 2L, OrderStatus.SHIPPED, 3_000_000L);
        Order disputed = makeOrder(4L, 13L, 2L, OrderStatus.DISPUTED, 4_000_000L);
        when(orderRepository.findBySellerIdOrderByCreatedAtDesc(2L))
                .thenReturn(List.of(awaiting, paid, shipped, disputed));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(java.util.Optional.of(awaiting));
        when(orderRepository.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(paid));
        when(orderRepository.findByIdForUpdate(3L)).thenReturn(java.util.Optional.of(shipped));
        when(orderRepository.findByIdForUpdate(4L)).thenReturn(java.util.Optional.of(disputed));

        service.banUser(2L, 99L);

        assertEquals(OrderStatus.CANCELLED_UNPAID, awaiting.getStatus());
        verify(walletFacade).unfreezeFunds(eq(10L), eq(1_000_000L), anyString());
        assertEquals(OrderStatus.REFUNDED, paid.getStatus());
        verify(walletFacade).refundOrder(eq(11L), eq(2L), eq(2_000_000L), anyString());
        assertEquals(OrderStatus.SHIPPED, shipped.getStatus());
        assertEquals(OrderStatus.DISPUTED, disputed.getStatus());
    }

    @Test
    @DisplayName("Khóa Buyer: đơn chờ thanh toán hủy & hoàn đóng băng; đơn PAID giữ nguyên, báo Seller khoan gửi và báo Admin")
    void testBanBuyer_OrdersHandling() {
        User buyer = makeUser(2L, "buyer2", UserStatus.ACTIVE);
        when(userRepository.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(buyer));

        Order awaiting = makeOrder(1L, 2L, 20L, OrderStatus.AWAITING_PAYMENT, 1_000_000L);
        Order paid = makeOrder(2L, 2L, 21L, OrderStatus.PAID, 2_000_000L);
        when(orderRepository.findByBuyerIdOrderByCreatedAtDesc(2L)).thenReturn(List.of(awaiting, paid));
        when(orderRepository.findByIdForUpdate(1L)).thenReturn(java.util.Optional.of(awaiting));
        when(orderRepository.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(paid));

        User admin = makeUser(99L, "admin", UserStatus.ACTIVE);
        admin.setRole(UserRole.ROLE_ADMIN);
        when(userRepository.findAll()).thenReturn(List.of(admin));

        service.banUser(2L, 99L);

        assertEquals(OrderStatus.CANCELLED_UNPAID, awaiting.getStatus());
        verify(walletFacade).unfreezeFunds(eq(2L), eq(1_000_000L), anyString());
        assertEquals(OrderStatus.PAID, paid.getStatus());
        // Báo người bán khoan gửi hàng
        verify(notificationFacade).sendNotification(eq(21L), eq("GENERAL"), anyString(), contains("KHOAN GỬI HÀNG"), anyString());
    }

    @Test
    @DisplayName("Admin hủy & hoàn tiền đơn PAID của Buyer bị khóa để người bán có thể Relist")
    void testAdminRefundOrderForBannedBuyer() {
        Order paid = makeOrder(5L, 2L, 20L, OrderStatus.PAID, 2_500_000L);
        User bannedBuyer = makeUser(2L, "buyer2", UserStatus.BANNED);
        when(orderRepository.findByIdForUpdate(5L)).thenReturn(java.util.Optional.of(paid));
        when(userRepository.findById(2L)).thenReturn(java.util.Optional.of(bannedBuyer));

        Order result = service.adminRefundOrderForBannedBuyer(5L, 99L);

        assertEquals(OrderStatus.REFUNDED, result.getStatus());
        verify(walletFacade).refundOrder(eq(2L), eq(5L), eq(2_500_000L), anyString());
        verify(notificationFacade).sendNotification(eq(20L), eq("GENERAL"), anyString(), anyString(), anyString());
    }
}
