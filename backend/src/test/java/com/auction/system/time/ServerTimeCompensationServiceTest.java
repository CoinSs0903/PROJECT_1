package com.auction.system.time;

import com.auction.auction.entity.Auction;
import com.auction.auction.entity.AuctionStatus;
import com.auction.auction.repository.AuctionRepository;
import com.auction.order.entity.Order;
import com.auction.order.entity.OrderStatus;
import com.auction.order.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class ServerTimeCompensationServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void compensatesOnlyOpenAuctionsAndOrdersByDowntime() {
        AuctionRepository auctionRepo = mock(AuctionRepository.class);
        OrderRepository orderRepo = mock(OrderRepository.class);

        LocalDateTime base = LocalDateTime.of(2026, 12, 28, 10, 0);
        Auction active = auction(AuctionStatus.ACTIVE, base, base.plusHours(2));
        Auction scheduled = auction(AuctionStatus.SCHEDULED, base.plusHours(1), base.plusHours(3));
        Auction pending = auction(AuctionStatus.PENDING_APPROVAL, base.plusHours(2), base.plusHours(4));
        Auction ended = auction(AuctionStatus.ENDED_SOLD, base.minusHours(5), base.minusHours(1));
        Auction canceled = auction(AuctionStatus.CANCELED, base, base.plusHours(1));

        Order awaiting = order(OrderStatus.AWAITING_PAYMENT, base.plusHours(24), null, null);
        Order shipped = order(OrderStatus.SHIPPED, base.plusHours(24), base.plusHours(1), null);
        Order disputed = order(OrderStatus.DISPUTED, base.plusHours(24), base.plusHours(1), base.plusHours(4));
        Order completed = order(OrderStatus.COMPLETED, base.plusHours(24), base.plusHours(1), base.plusHours(4));

        when(auctionRepo.findAll()).thenReturn(List.of(active, scheduled, pending, ended, canceled));
        when(orderRepo.findAll()).thenReturn(List.of(awaiting, shipped, disputed, completed));

        Path stateFile = tempDir.resolve("time_state.txt");
        Instant now = Instant.parse("2026-12-29T12:00:00Z");
        Instant lastSeen = now.minus(Duration.ofHours(2));
        ServerTimeStateStore store = new ServerTimeStateStore(stateFile);
        store.writeLastSeen(lastSeen);

        ServerTimeCompensationService service =
                new ServerTimeCompensationService(auctionRepo, orderRepo, store, true);

        ServerTimeCompensationService.CompensationReport report = service.compensateOnStartup(now);

        assertTrue(report.isShifted());
        assertEquals(Duration.ofHours(2), report.getDowntime());
        assertEquals(3, report.getAuctionsShifted());
        assertEquals(3, report.getOrdersShifted());

        // ACTIVE: chỉ dời end_time, giữ nguyên start_time
        assertEquals(base, active.getStartTime());
        assertEquals(base.plusHours(4), active.getEndTime());

        // SCHEDULED / PENDING_APPROVAL: dời cả start_time và end_time
        assertEquals(base.plusHours(3), scheduled.getStartTime());
        assertEquals(base.plusHours(5), scheduled.getEndTime());
        assertEquals(base.plusHours(4), pending.getStartTime());
        assertEquals(base.plusHours(6), pending.getEndTime());

        // Phiên đã kết thúc: không đổi
        assertEquals(base.minusHours(5), ended.getStartTime());
        assertEquals(base.minusHours(1), ended.getEndTime());
        assertEquals(base, canceled.getStartTime());

        // Orders đang mở được cộng bù đúng trường thời hạn
        assertEquals(base.plusHours(26), awaiting.getPaymentDeadline());
        assertEquals(base.plusHours(3), shipped.getShippedAt());
        assertEquals(base.plusHours(6), disputed.getDisputeDeadline());
        // Order đã COMPLETED giữ nguyên lịch sử
        assertEquals(base.plusHours(24), completed.getPaymentDeadline());
        assertEquals(base.plusHours(1), completed.getShippedAt());

        verify(auctionRepo).saveAll(anyList());
        verify(orderRepo).saveAll(anyList());
    }

    @Test
    void firstRunWithoutStateFileDoesNotShiftAnything() {
        AuctionRepository auctionRepo = mock(AuctionRepository.class);
        OrderRepository orderRepo = mock(OrderRepository.class);
        ServerTimeStateStore store = new ServerTimeStateStore(tempDir.resolve("missing.txt"));
        ServerTimeCompensationService service =
                new ServerTimeCompensationService(auctionRepo, orderRepo, store, true);

        ServerTimeCompensationService.CompensationReport report =
                service.compensateOnStartup(Instant.parse("2026-12-29T12:00:00Z"));

        assertTrue(report.isFirstRun());
        assertFalse(report.isShifted());
        verifyNoInteractions(auctionRepo, orderRepo);
    }

    @Test
    void clockMovedBackwardsDoesNotShift() {
        AuctionRepository auctionRepo = mock(AuctionRepository.class);
        OrderRepository orderRepo = mock(OrderRepository.class);
        Path stateFile = tempDir.resolve("time_state.txt");
        Instant now = Instant.parse("2026-12-29T10:00:00Z");
        ServerTimeStateStore store = new ServerTimeStateStore(stateFile);
        store.writeLastSeen(now.plus(Duration.ofMinutes(5)));

        ServerTimeCompensationService service =
                new ServerTimeCompensationService(auctionRepo, orderRepo, store, true);

        ServerTimeCompensationService.CompensationReport report = service.compensateOnStartup(now);

        assertFalse(report.isShifted());
        assertTrue(report.getDowntime().isZero());
        verifyNoInteractions(auctionRepo, orderRepo);
    }

    @Test
    void stateStoreRoundTripsEpochMillisAndIgnoresCorruptFile() throws Exception {
        Path stateFile = tempDir.resolve("nested/time_state.txt");
        ServerTimeStateStore store = new ServerTimeStateStore(stateFile);
        Instant instant = Instant.parse("2026-12-29T12:34:56.789Z");

        assertTrue(store.readLastSeen().isEmpty());
        store.writeLastSeen(instant);
        assertEquals(Long.toString(instant.toEpochMilli()), Files.readString(stateFile).trim());
        assertEquals(instant, store.readLastSeen().orElseThrow());

        Files.writeString(stateFile, "not-a-number");
        assertTrue(store.readLastSeen().isEmpty());
    }

    private static Auction auction(AuctionStatus status, LocalDateTime start, LocalDateTime end) {
        Auction a = new Auction();
        a.setStatus(status);
        a.setStartTime(start.truncatedTo(ChronoUnit.MILLIS));
        a.setEndTime(end.truncatedTo(ChronoUnit.MILLIS));
        return a;
    }

    private static Order order(OrderStatus status, LocalDateTime paymentDeadline,
                               LocalDateTime shippedAt, LocalDateTime disputeDeadline) {
        Order o = new Order();
        o.setStatus(status);
        o.setPaymentDeadline(paymentDeadline);
        o.setShippedAt(shippedAt);
        o.setDisputeDeadline(disputeDeadline);
        return o;
    }
}
