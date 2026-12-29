package com.auction.realtime.dto;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Sự kiện nội bộ phát sau khi transaction khóa tài khoản / refund hoàn tất.
 * Dùng để đẩy tín hiệu "refresh" realtime tới các màn hình đang mở của
 * người mua, người bán và admin mà không cần người dùng tự bấm F5.
 */
public class LiveRefreshEvent {

    private final Set<Long> auctionIds;
    private final Set<Long> orderIds;
    private final Set<Long> userIds;
    private final Set<Long> bannedUserIds;

    public LiveRefreshEvent(Set<Long> auctionIds, Set<Long> orderIds, Set<Long> userIds) {
        this(auctionIds, orderIds, userIds, Collections.emptySet());
    }

    public LiveRefreshEvent(Set<Long> auctionIds, Set<Long> orderIds, Set<Long> userIds,
                            Set<Long> bannedUserIds) {
        this.auctionIds = copy(auctionIds);
        this.orderIds = copy(orderIds);
        this.userIds = copy(userIds);
        this.bannedUserIds = copy(bannedUserIds);
    }

    private static Set<Long> copy(Set<Long> source) {
        if (source == null || source.isEmpty()) {
            return Collections.emptySet();
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(source));
    }

    public Set<Long> getAuctionIds() {
        return auctionIds;
    }

    public Set<Long> getOrderIds() {
        return orderIds;
    }

    public Set<Long> getUserIds() {
        return userIds;
    }

    public Set<Long> getBannedUserIds() {
        return bannedUserIds;
    }

    public boolean isEmpty() {
        return auctionIds.isEmpty() && orderIds.isEmpty() && userIds.isEmpty() && bannedUserIds.isEmpty();
    }
}
