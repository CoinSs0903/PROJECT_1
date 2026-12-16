package com.auction.catalog.dto;

import com.auction.catalog.entity.Item;
import com.auction.catalog.entity.ItemCondition;

import java.time.LocalDateTime;
import java.util.List;

public class ItemResponseDto {
    private Long id;
    private Long sellerId;
    private Long categoryId;
    private String categoryName;
    private String title;
    private String description;
    private ItemCondition itemCondition;
    private String mainImageUrl;
    private List<String> imageUrls;
    private LocalDateTime createdAt;

    public ItemResponseDto() {}

    private static final String DEFAULT_WATCH_PLACEHOLDER =
            "https://images.unsplash.com/photo-1523275335684-37898b6baf30?w=600&auto=format&fit=crop&q=60";

    public static String resolvePrimaryImage(String mainImageUrl, List<String> imageUrls) {
        boolean hasMain = mainImageUrl != null && !mainImageUrl.isBlank();
        boolean isPlaceholder = hasMain && DEFAULT_WATCH_PLACEHOLDER.equals(mainImageUrl.trim());
        if ((!hasMain || isPlaceholder) && imageUrls != null && !imageUrls.isEmpty()) {
            for (String url : imageUrls) {
                if (url != null && !url.isBlank()) {
                    return url;
                }
            }
        }
        return hasMain ? mainImageUrl : DEFAULT_WATCH_PLACEHOLDER;
    }

    public static ItemResponseDto fromEntity(Item item, String categoryName, List<String> imageUrls) {
        ItemResponseDto dto = new ItemResponseDto();
        dto.setId(item.getId());
        dto.setSellerId(item.getSellerId());
        dto.setCategoryId(item.getCategoryId());
        dto.setCategoryName(categoryName);
        dto.setTitle(item.getTitle());
        dto.setDescription(item.getDescription());
        dto.setItemCondition(item.getItemCondition());
        dto.setMainImageUrl(resolvePrimaryImage(item.getMainImageUrl(), imageUrls));
        dto.setImageUrls(imageUrls);
        dto.setCreatedAt(item.getCreatedAt());
        return dto;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getSellerId() {
        return sellerId;
    }

    public void setSellerId(Long sellerId) {
        this.sellerId = sellerId;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public void setCategoryName(String categoryName) {
        this.categoryName = categoryName;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public ItemCondition getItemCondition() {
        return itemCondition;
    }

    public void setItemCondition(ItemCondition itemCondition) {
        this.itemCondition = itemCondition;
    }

    public String getMainImageUrl() {
        return mainImageUrl;
    }

    public void setMainImageUrl(String mainImageUrl) {
        this.mainImageUrl = mainImageUrl;
    }

    public List<String> getImageUrls() {
        return imageUrls;
    }

    public void setImageUrls(List<String> imageUrls) {
        this.imageUrls = imageUrls;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}

