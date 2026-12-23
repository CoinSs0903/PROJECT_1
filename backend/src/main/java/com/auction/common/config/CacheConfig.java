package com.auction.common.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cache nhe cho cac du lieu doc nhieu / ghi it (danh sach phien dau gia, danh muc).
 *
 * <p>Su dung Spring Cache abstraction voi {@link ConcurrentMapCacheManager} (cache trong
 * bo nho, khong can Redis/Docker). Nho vay:</p>
 * <ul>
 *   <li>Giam tai SELECT cho MySQL khi nhieu nguoi cung F5 trang chu.</li>
 *   <li>Khong co phu thuoc ben ngoai nen khong the "chet theo Redis"; neu cache khong
 *       san sang (bi disable / chua co entry) thi method tu dong doc thang MySQL.</li>
 *   <li>Co the doi sang Redis sau nay chi bang cach thay {@code CacheManager} bean,
 *       ma khong phai sua service.</li>
 * </ul>
 */
@Configuration
@EnableCaching
@ConditionalOnProperty(name = "app.cache.enabled", havingValue = "true", matchIfMissing = true)
public class CacheConfig {

    public static final String AUCTION_SEARCH = "auctionSearch";
    public static final String SCHEDULED_AUCTIONS = "scheduledAuctions";
    public static final String CATEGORIES = "categories";

    @Bean
    public CacheManager cacheManager() {
        ConcurrentMapCacheManager manager = new ConcurrentMapCacheManager(
                AUCTION_SEARCH, SCHEDULED_AUCTIONS, CATEGORIES);
        // Khong cache gia tri null -> tranh "cache am" che mat du lieu vua duoc tao.
        manager.setAllowNullValues(false);
        return manager;
    }
}
