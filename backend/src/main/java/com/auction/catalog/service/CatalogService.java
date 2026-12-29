package com.auction.catalog.service;

import com.auction.catalog.dto.CreateItemRequest;
import com.auction.catalog.dto.ItemResponseDto;
import com.auction.catalog.entity.Category;
import com.auction.catalog.entity.Item;
import com.auction.catalog.entity.ItemImage;
import com.auction.catalog.repository.CategoryRepository;
import com.auction.catalog.repository.ItemImageRepository;
import com.auction.catalog.repository.ItemRepository;
import com.auction.common.exception.AppException;
import com.auction.common.exception.ErrorCode;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class CatalogService {

    private final CategoryRepository categoryRepository;
    private final ItemRepository itemRepository;
    private final ItemImageRepository itemImageRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.auction.auction.repository.AuctionRepository auctionRepository;

    private void ensureNotLocked(Long itemId) {
        if (auctionRepository == null) return;
        boolean locked = auctionRepository.findByItemIdOrderByCreatedAtDesc(itemId).stream()
                .anyMatch(a -> a.getStatus() == com.auction.auction.entity.AuctionStatus.ACTIVE
                        || a.getStatus() == com.auction.auction.entity.AuctionStatus.SCHEDULED);
        if (locked) {
            throw new com.auction.common.exception.AppException(com.auction.common.exception.ErrorCode.BAD_REQUEST,
                    "Không thể sửa hoặc xóa sản phẩm khi phiên đấu giá đang hoạt động hoặc đã lên lịch.");
        }
    }

    public CatalogService(CategoryRepository categoryRepository,
                          ItemRepository itemRepository,
                          ItemImageRepository itemImageRepository) {
        this.categoryRepository = categoryRepository;
        this.itemRepository = itemRepository;
        this.itemImageRepository = itemImageRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    @org.springframework.core.annotation.Order(1)
    @Transactional
    public void initSampleCategoriesIfEmpty() {
        if (categoryRepository.count() == 0) {
            saveCategory("Điện Thoại & Máy Tính Bảng", "dien-thoai-may-tinh-bang", 1);
            saveCategory("Laptop & Máy Tính", "laptop-may-tinh", 2);
            saveCategory("Đồng Hồ Cơ & Phụ Kiện", "dong-ho-co-phu-kien", 3);
            saveCategory("Máy Ảnh & Thiết Bị Quang Học", "may-anh-thiet-bi-quang-hoc", 4);
            saveCategory("Đồ Cổ & Đồ Sưu Tầm", "do-co-do-suu-tam", 5);
            saveCategory("Thời Trang & Túi Hiệu", "thoi-trang-tui-hieu", 6);
        }
    }

    private void saveCategory(String name, String slug, int order) {
        Category c = new Category();
        c.setName(name);
        c.setSlug(slug);
        c.setDisplayOrder(order);
        categoryRepository.save(c);
    }

    @Cacheable(cacheNames = com.auction.common.config.CacheConfig.CATEGORIES, key = "'all'")
    @Transactional(readOnly = true)
    public List<Category> getAllCategories() {
        return categoryRepository.findAll();
    }

    public Category getCategoryById(Long id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.CATEGORY_NOT_FOUND));
    }

    private static final String DEFAULT_PLACEHOLDER_URL =
            "https://images.unsplash.com/photo-1523275335684-37898b6baf30?w=600&auto=format&fit=crop&q=60";

    @Transactional
    public ItemResponseDto createItem(Long sellerId, CreateItemRequest request) {
        Category category = getCategoryById(request.getCategoryId());

        List<String> validExtraUrls = new ArrayList<>();
        if (request.getAdditionalImageUrls() != null) {
            for (String url : request.getAdditionalImageUrls()) {
                if (url != null && !url.isBlank()) {
                    validExtraUrls.add(url.trim());
                }
            }
        }

        String primaryUrl = (request.getMainImageUrl() != null && !request.getMainImageUrl().isBlank())
                ? request.getMainImageUrl().trim()
                : null;

        // Luôn ưu tiên tấm ảnh đầu tiên của người bán làm ảnh đại diện chính
        if ((primaryUrl == null || DEFAULT_PLACEHOLDER_URL.equals(primaryUrl)) && !validExtraUrls.isEmpty()) {
            primaryUrl = validExtraUrls.remove(0);
        }
        if (primaryUrl == null) {
            primaryUrl = DEFAULT_PLACEHOLDER_URL;
        }

        Item item = new Item();
        item.setSellerId(sellerId);
        item.setCategoryId(category.getId());
        item.setTitle(request.getTitle());
        item.setDescription(request.getDescription());
        item.setItemCondition(request.getItemCondition());
        item.setMainImageUrl(primaryUrl);

        Item savedItem = itemRepository.save(item);

        int order = 1;
        for (String url : validExtraUrls) {
            ItemImage img = new ItemImage();
            img.setItemId(savedItem.getId());
            img.setImageUrl(url);
            img.setDisplayOrder(order++);
            itemImageRepository.save(img);
        }

        List<String> images = itemImageRepository.findByItemIdOrderByDisplayOrderAsc(savedItem.getId())
                .stream().map(ItemImage::getImageUrl).collect(Collectors.toList());

        return ItemResponseDto.fromEntity(savedItem, category.getName(), images);
    }

    @Transactional
    public ItemResponseDto replaceItemImages(Long sellerId, Long itemId, List<String> allImageUrls) {
        Item item = itemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new AppException(ErrorCode.ITEM_NOT_FOUND));
        if (!item.getSellerId().equals(sellerId)) {
            throw new AppException(ErrorCode.ITEM_NOT_OWNED);
        }
        ensureNotLocked(itemId);
        List<String> cleaned = new ArrayList<>();
        if (allImageUrls != null) {
            for (String u : allImageUrls) {
                if (u != null && !u.isBlank()) {
                    cleaned.add(u.trim());
                }
            }
        }
        if (cleaned.isEmpty()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Vui lòng chọn ít nhất 1 ảnh.");
        }

        // Tấm ảnh đầu tiên làm ảnh đại diện chính
        item.setMainImageUrl(cleaned.get(0));
        Item saved = itemRepository.save(item);

        itemImageRepository.deleteByItemId(saved.getId());
        for (int i = 1; i < cleaned.size(); i++) {
            ItemImage img = new ItemImage();
            img.setItemId(saved.getId());
            img.setImageUrl(cleaned.get(i));
            img.setDisplayOrder(i);
            itemImageRepository.save(img);
        }

        String catName = categoryRepository.findById(saved.getCategoryId())
                .map(Category::getName).orElse("Khác");
        List<String> extraImages = itemImageRepository.findByItemIdOrderByDisplayOrderAsc(saved.getId())
                .stream().map(ItemImage::getImageUrl).collect(Collectors.toList());
        return ItemResponseDto.fromEntity(saved, catName, extraImages);
    }

    @Transactional
    public ItemResponseDto updateItem(Long sellerId, Long itemId, CreateItemRequest request) {
        Item item = itemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new AppException(ErrorCode.ITEM_NOT_FOUND));

        if (!item.getSellerId().equals(sellerId)) {
            throw new AppException(ErrorCode.ITEM_NOT_OWNED);
        }
        ensureNotLocked(itemId);

        Category category = getCategoryById(request.getCategoryId());
        item.setCategoryId(category.getId());
        item.setTitle(request.getTitle());
        item.setDescription(request.getDescription());
        item.setItemCondition(request.getItemCondition());
        if (request.getMainImageUrl() != null && !request.getMainImageUrl().isBlank()) {
            item.setMainImageUrl(request.getMainImageUrl());
        }

        Item updatedItem = itemRepository.save(item);

        List<String> images = itemImageRepository.findByItemIdOrderByDisplayOrderAsc(updatedItem.getId())
                .stream().map(ItemImage::getImageUrl).collect(Collectors.toList());

        return ItemResponseDto.fromEntity(updatedItem, category.getName(), images);
    }

    @Transactional(readOnly = true)
    public List<ItemResponseDto> getItemsBySeller(Long sellerId) {
        return itemRepository.findBySellerIdOrderByCreatedAtDesc(sellerId).stream()
                .map(item -> {
                    String catName = categoryRepository.findById(item.getCategoryId())
                            .map(Category::getName).orElse("Khác");
                    List<String> images = itemImageRepository.findByItemIdOrderByDisplayOrderAsc(item.getId())
                            .stream().map(ItemImage::getImageUrl).collect(Collectors.toList());
                    return ItemResponseDto.fromEntity(item, catName, images);
                })
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ItemResponseDto getItemDetail(Long itemId) {
        Item item = itemRepository.findById(itemId)
                .orElseThrow(() -> new AppException(ErrorCode.ITEM_NOT_FOUND));
        String catName = categoryRepository.findById(item.getCategoryId())
                .map(Category::getName).orElse("Khác");
        List<String> images = itemImageRepository.findByItemIdOrderByDisplayOrderAsc(item.getId())
                .stream().map(ItemImage::getImageUrl).collect(Collectors.toList());
        return ItemResponseDto.fromEntity(item, catName, images);
    }

    @Transactional
    public void deleteItemById(Long itemId) {
        // Khóa dòng sản phẩm để không xóa/sửa trong lúc một phiên đấu giá đang được tạo từ sản phẩm này.
        itemRepository.findByIdForUpdate(itemId);
        itemImageRepository.deleteByItemId(itemId);
        itemRepository.deleteById(itemId);
    }
}

