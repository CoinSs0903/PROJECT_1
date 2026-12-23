package com.auction.catalog.controller;

import com.auction.auction.dto.CreateAuctionRequest;
import com.auction.auction.entity.Auction;
import com.auction.auction.entity.AuctionStatus;
import com.auction.auction.repository.AuctionRepository;
import com.auction.auction.service.AuctionService;
import com.auction.catalog.dto.CreateItemRequest;
import com.auction.catalog.dto.ItemResponseDto;
import com.auction.catalog.entity.ItemCondition;
import com.auction.catalog.service.CatalogService;
import com.auction.common.service.FileStorageService;
import com.auction.user.security.CustomUserDetails;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@Controller
@RequestMapping("/items")
public class ItemController {

    private static final DateTimeFormatter HTML_DT_LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    private final CatalogService catalogService;
    private final FileStorageService fileStorageService;
    private final AuctionService auctionService;
    private final AuctionRepository auctionRepository;

    public ItemController(
            CatalogService catalogService,
            FileStorageService fileStorageService,
            AuctionService auctionService,
            AuctionRepository auctionRepository) {
        this.catalogService = catalogService;
        this.fileStorageService = fileStorageService;
        this.auctionService = auctionService;
        this.auctionRepository = auctionRepository;
    }

    @GetMapping
    public String listMyItems(@AuthenticationPrincipal CustomUserDetails userDetails, Model model) {
        if (userDetails != null) {
            model.addAttribute("items", catalogService.getItemsBySeller(userDetails.getId()));
        }
        return "catalog/my-items";
    }

    private boolean hasLockedAuction(Long itemId) {
        return auctionRepository.findByItemIdOrderByCreatedAtDesc(itemId).stream()
                .anyMatch(a -> a.getStatus() == AuctionStatus.ACTIVE || a.getStatus() == AuctionStatus.SCHEDULED);
    }

    private boolean isOwner(Long itemId, Long userId) {
        if (userId == null) return false;
        return catalogService.getItemDetail(itemId).getSellerId().equals(userId);
    }

    @GetMapping("/new")
    public String showCreateForm(Model model) {
        if (!model.containsAttribute("itemRequest")) {
            model.addAttribute("itemRequest", new CreateItemRequest());
        }
        model.addAttribute("categories", catalogService.getAllCategories());
        return "catalog/item-form";
    }

    @PostMapping(consumes = {MediaType.MULTIPART_FORM_DATA_VALUE, MediaType.APPLICATION_FORM_URLENCODED_VALUE})
    public String createItem(@AuthenticationPrincipal CustomUserDetails userDetails,
                             @Valid @ModelAttribute("itemRequest") CreateItemRequest request,
                             BindingResult bindingResult,
                             @RequestParam(value = "imageFiles", required = false) List<MultipartFile> imageFiles,
                             @RequestParam(value = "mainImageFile", required = false) MultipartFile paramMainFile,
                             @RequestParam(value = "additionalImageFiles", required = false) List<MultipartFile> paramExtraFiles,
                             @RequestParam(value = "submitForAuction", defaultValue = "false") boolean submitForAuction,
                             @RequestParam(value = "startingPrice", defaultValue = "100000") long startingPrice,
                             @RequestParam(value = "stepPrice", defaultValue = "10000") long stepPrice,
                             @RequestParam(value = "reservePrice", required = false) Long reservePrice,
                             @RequestParam(value = "buyItNowPrice", required = false) Long buyItNowPrice,
                             @RequestParam(value = "shippingFee", defaultValue = "0") long shippingFee,
                             @RequestParam(value = "durationDays", defaultValue = "3") int durationDays,
                             RedirectAttributes redirectAttributes,
                             Model model) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("categories", catalogService.getAllCategories());
            return "catalog/item-form";
        }

        // Kiểm tra toàn bộ thông số đấu giá TRƯỚC khi lưu mặt hàng để mặt hàng nhập lỗi không bao giờ bị đẩy lên hệ thống
        if (startingPrice <= 0) {
            redirectAttributes.addFlashAttribute("itemRequest", request);
            redirectAttributes.addFlashAttribute("errorMessage", "Giá khởi điểm phải lớn hơn 0.");
            return "redirect:/items/new";
        }
        if (shippingFee < 0) {
            redirectAttributes.addFlashAttribute("itemRequest", request);
            redirectAttributes.addFlashAttribute("errorMessage", "Phí vận chuyển không được âm.");
            return "redirect:/items/new";
        }
        if (reservePrice != null && reservePrice < startingPrice) {
            redirectAttributes.addFlashAttribute("itemRequest", request);
            redirectAttributes.addFlashAttribute("errorMessage", "Giá sàn ẩn phải lớn hơn hoặc bằng giá khởi điểm.");
            return "redirect:/items/new";
        }
        if (buyItNowPrice != null) {
            long threshold = (reservePrice != null) ? reservePrice : startingPrice;
            if (buyItNowPrice <= threshold) {
                redirectAttributes.addFlashAttribute("itemRequest", request);
                redirectAttributes.addFlashAttribute("errorMessage", "Giá mua ngay phải lớn hơn giá sàn hoặc giá khởi điểm.");
                return "redirect:/items/new";
            }
        }

        ItemResponseDto created = null;
        try {
            List<String> orderedUrls = new ArrayList<>();

            if (request.getMainImageUrl() != null && !request.getMainImageUrl().isBlank()) {
                orderedUrls.add(request.getMainImageUrl().trim());
            }
            if (request.getAdditionalImageUrls() != null) {
                for (String u : request.getAdditionalImageUrls()) {
                    if (u != null && !u.isBlank()) {
                        orderedUrls.add(u.trim());
                    }
                }
            }

            if (orderedUrls.isEmpty()) {
                if (imageFiles != null) {
                    for (MultipartFile f : imageFiles) {
                        if (f != null && !f.isEmpty()) {
                            orderedUrls.add(fileStorageService.storeImage(f));
                        }
                    }
                }
                MultipartFile effectiveMain = (request.getMainImageFile() != null && !request.getMainImageFile().isEmpty())
                        ? request.getMainImageFile() : paramMainFile;
                if (effectiveMain != null && !effectiveMain.isEmpty()) {
                    orderedUrls.add(0, fileStorageService.storeImage(effectiveMain));
                }
                List<MultipartFile> effectiveExtras = (request.getAdditionalImageFiles() != null && !request.getAdditionalImageFiles().isEmpty())
                        ? request.getAdditionalImageFiles() : paramExtraFiles;
                if (effectiveExtras != null) {
                    for (MultipartFile f : effectiveExtras) {
                        if (f != null && !f.isEmpty()) {
                            orderedUrls.add(fileStorageService.storeImage(f));
                        }
                    }
                }
            }

            // Không bắt buộc phải upload ảnh: CatalogService sẽ dùng ảnh mặc định nếu trống
            if (!orderedUrls.isEmpty()) {
                request.setMainImageUrl(orderedUrls.get(0));
                request.setAdditionalImageUrls(orderedUrls.size() > 1
                        ? new ArrayList<>(orderedUrls.subList(1, orderedUrls.size()))
                        : new ArrayList<>());
            } else {
                request.setMainImageUrl(null);
                request.setAdditionalImageUrls(new ArrayList<>());
            }

            created = catalogService.createItem(userDetails.getId(), request);

            CreateAuctionRequest aucReq = new CreateAuctionRequest();
            aucReq.setItemId(created.getId());
            aucReq.setStartingPrice(startingPrice);
            // Theo SRS BR-10: bước giá do hệ thống tự tính theo bậc cố định
            aucReq.setStepPrice(com.auction.common.util.MoneyUtil.calculateBidIncrement(startingPrice));
            aucReq.setReservePrice(reservePrice);
            aucReq.setBuyItNowPrice(buyItNowPrice);
            aucReq.setShippingFee(shippingFee);
            aucReq.setDurationDays(durationDays > 0 ? durationDays : 3);
            Auction submitted = auctionService.submitAuctionForApproval(userDetails.getId(), aucReq);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã đăng mặt hàng và gửi sang cho Admin kiểm duyệt & xếp lịch mở phiên!");
            return "redirect:/auctions/" + submitted.getId();
        } catch (Exception e) {
            if (created != null && created.getId() != null) {
                try {
                    catalogService.deleteItemById(created.getId());
                } catch (Exception ignored) {
                }
            }
            redirectAttributes.addFlashAttribute("itemRequest", request);
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/items/new";
        }
    }

    @PostMapping("/{id}/update")
    public String updateItemInfo(@PathVariable("id") Long id,
                                 @AuthenticationPrincipal CustomUserDetails userDetails,
                                 @RequestParam("title") String title,
                                 @RequestParam(value = "description", required = false) String description,
                                 @RequestParam("categoryId") Long categoryId,
                                 @RequestParam(value = "itemCondition", defaultValue = "USED") ItemCondition itemCondition,
                                 RedirectAttributes redirectAttributes) {
        try {
            if (userDetails == null) return "redirect:/login";
            if (!isOwner(id, userDetails.getId())) {
                throw new IllegalArgumentException("Bạn không có quyền chỉnh sửa sản phẩm này.");
            }
            if (hasLockedAuction(id)) {
                throw new IllegalStateException("Không thể sửa sản phẩm đang có phiên đấu giá hoạt động hoặc đã lên lịch.");
            }
            if (title == null || title.isBlank()) {
                throw new IllegalArgumentException("Tên sản phẩm không được để trống.");
            }
            CreateItemRequest req = new CreateItemRequest();
            req.setTitle(title.trim());
            req.setDescription(description);
            req.setCategoryId(categoryId);
            req.setItemCondition(itemCondition != null ? itemCondition : ItemCondition.USED);
            catalogService.updateItem(userDetails.getId(), id, req);
            redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật thông tin sản phẩm thành công!");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/items/" + id;
    }

    @PostMapping("/{id}/delete")
    public String deleteItem(@PathVariable("id") Long id,
                             @AuthenticationPrincipal CustomUserDetails userDetails,
                             RedirectAttributes redirectAttributes) {
        try {
            if (userDetails == null) return "redirect:/login";
            if (!isOwner(id, userDetails.getId())) {
                throw new IllegalArgumentException("Bạn không có quyền xóa sản phẩm này.");
            }
            if (hasLockedAuction(id)) {
                throw new IllegalStateException("Không thể xóa sản phẩm đang có phiên đấu giá hoạt động hoặc đã lên lịch.");
            }
            if (!auctionRepository.findByItemIdOrderByCreatedAtDesc(id).isEmpty()) {
                throw new IllegalStateException("Không thể xóa sản phẩm đã có phiên đấu giá. Vui lòng hủy/gửi duyệt lại hoặc liên hệ Admin.");
            }
            catalogService.deleteItemById(id);
            redirectAttributes.addFlashAttribute("successMessage", "Đã xóa sản phẩm thành công!");
            return "redirect:/items";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/items/" + id;
        }
    }

    @PostMapping("/{id}/images")
    public String updateItemImages(@PathVariable("id") Long id,
                                   @AuthenticationPrincipal CustomUserDetails userDetails,
                                   @RequestParam(value = "uploadedUrls", required = false) List<String> uploadedUrls,
                                   @RequestParam(value = "imageFiles", required = false) List<MultipartFile> imageFiles,
                                   RedirectAttributes redirectAttributes) {
        try {
            if (userDetails == null) return "redirect:/login";
            if (!isOwner(id, userDetails.getId())) {
                throw new IllegalArgumentException("Bạn không có quyền chỉnh sửa ảnh sản phẩm này.");
            }
            if (hasLockedAuction(id)) {
                throw new IllegalStateException("Không thể sửa ảnh sản phẩm khi phiên đấu giá đang hoạt động hoặc đã lên lịch.");
            }
            List<String> urls = new ArrayList<>();
            if (uploadedUrls != null) {
                for (String u : uploadedUrls) {
                    if (u != null && !u.isBlank()) {
                        urls.add(u.trim());
                    }
                }
            }
            if (urls.isEmpty() && imageFiles != null) {
                for (MultipartFile f : imageFiles) {
                    if (f != null && !f.isEmpty()) {
                        urls.add(fileStorageService.storeImage(f));
                    }
                }
            }
            catalogService.replaceItemImages(userDetails.getId(), id, urls);
            redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật ảnh sản phẩm (tấm ảnh đầu tiên là ảnh đại diện)!");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/items/" + id;
    }

    @GetMapping("/{id}")
    public String viewItemDetail(@PathVariable("id") Long id,
                                 @AuthenticationPrincipal CustomUserDetails userDetails,
                                 Model model) {
        ItemResponseDto item = catalogService.getItemDetail(id);
        boolean isOwner = userDetails != null && userDetails.getId().equals(item.getSellerId());
        List<Auction> itemAuctions = auctionRepository.findByItemIdOrderByCreatedAtDesc(id);
        Auction latestAuction = itemAuctions.isEmpty() ? null : itemAuctions.get(0);
        boolean canSubmitNewAuction = latestAuction == null
                || (latestAuction.getStatus() != AuctionStatus.PENDING_APPROVAL
                && latestAuction.getStatus() != AuctionStatus.SCHEDULED
                && latestAuction.getStatus() != AuctionStatus.ACTIVE);

        model.addAttribute("item", item);
        model.addAttribute("isOwner", isOwner);
        model.addAttribute("itemLocked", hasLockedAuction(id));
        model.addAttribute("categories", catalogService.getAllCategories());
        model.addAttribute("latestAuction", latestAuction);
        model.addAttribute("canSubmitNewAuction", canSubmitNewAuction);
        model.addAttribute("defaultStartInput", LocalDateTime.now().withSecond(0).withNano(0).format(HTML_DT_LOCAL));
        return "catalog/item-detail";
    }
}
