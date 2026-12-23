package com.auction.common.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

/** Chủ động xóa cache khi dữ liệu nền thay đổi để tránh hiển thị dữ liệu cũ. */
@Component
public class CacheInvalidator {

    private CacheManager cacheManager;

    @Autowired(required = false)
    public void setCacheManager(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    public void evictCategories() {
        clear(CacheConfig.CATEGORIES);
    }

    public void evictAuctionCaches() {
        clear(CacheConfig.AUCTION_SEARCH);
        clear(CacheConfig.SCHEDULED_AUCTIONS);
    }

    public void evictAll() {
        evictCategories();
        evictAuctionCaches();
    }

    private void clear(String name) {
        if (cacheManager == null) return;
        Cache cache = cacheManager.getCache(name);
        if (cache != null) cache.clear();
    }
}
