package com.auction.common.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Don cache dinh ky de du lieu khong bi "cung" qua lau.
 *
 * <p>Cache trong bo nho cua {@code ConcurrentMapCacheManager} khong ho tro TTL san,
 * nen ta chu dong xoa theo chu ky:</p>
 * <ul>
 *   <li>Danh sach phien: TTL ngan (mac dinh 10s) de gia/phien moi hien thi kip thoi.</li>
 *   <li>Danh muc: TTL dai (mac dinh 5 phut) vi rat it thay doi.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "app.cache.enabled", havingValue = "true", matchIfMissing = true)
public class CacheCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(CacheCleanupTask.class);

    private final CacheManager cacheManager;

    public CacheCleanupTask(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @Scheduled(fixedDelayString = "${app.cache.auction-ttl-ms:10000}", initialDelayString = "${app.cache.auction-ttl-ms:10000}")
    public void evictAuctionCaches() {
        clear(CacheConfig.AUCTION_SEARCH);
        clear(CacheConfig.SCHEDULED_AUCTIONS);
    }

    @Scheduled(fixedDelayString = "${app.cache.category-ttl-ms:300000}", initialDelayString = "${app.cache.category-ttl-ms:300000}")
    public void evictCategories() {
        clear(CacheConfig.CATEGORIES);
    }

    private void clear(String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) {
            cache.clear();
            log.debug("Da don cache '{}'", cacheName);
        }
    }
}
