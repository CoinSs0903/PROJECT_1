package com.auction.system.controller;

import com.auction.auction.entity.Auction;
import com.auction.auction.entity.AuctionStatus;
import com.auction.auction.repository.AuctionRepository;
import com.auction.audit.entity.AuditLog;
import com.auction.audit.facade.AuditLogFacade;
import com.auction.audit.repository.AuditLogRepository;
import com.auction.catalog.dto.ItemResponseDto;
import com.auction.catalog.entity.Category;
import com.auction.catalog.entity.Item;
import com.auction.catalog.entity.ItemImage;
import com.auction.catalog.repository.CategoryRepository;
import com.auction.catalog.repository.ItemImageRepository;
import com.auction.catalog.repository.ItemRepository;
import com.auction.common.util.DateTimeUtil;
import com.auction.complaint.entity.Complaint;
import com.auction.complaint.service.ComplaintService;
import com.auction.notification.facade.NotificationFacade;
import com.auction.order.entity.Order;
import com.auction.order.repository.OrderRepository;
import com.auction.system.service.SystemConfigService;
import com.auction.system.service.ReportExportService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import com.auction.user.entity.User;
import com.auction.user.entity.UserStatus;
import com.auction.user.repository.UserRepository;
import com.auction.user.security.CustomUserDetails;
import com.auction.wallet.entity.Wallet;
import com.auction.wallet.entity.WalletType;
import com.auction.wallet.repository.WalletRepository;
import com.auction.wallet.facade.WalletFacade;
import com.auction.bidding.entity.ProxyBid;
import com.auction.bidding.repository.ProxyBidRepository;
import com.auction.common.config.CacheInvalidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private static final DateTimeFormatter HTML_DT_LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    private final UserRepository userRepository;
    private final AuctionRepository auctionRepository;
    private final ItemRepository itemRepository;
    private final ItemImageRepository itemImageRepository;
    private final CategoryRepository categoryRepository;
    private final OrderRepository orderRepository;
    private final WalletRepository walletRepository;
    private final AuditLogRepository auditLogRepository;
    private final AuditLogFacade auditLogFacade;
    private final NotificationFacade notificationFacade;
    private final ComplaintService complaintService;
    private final SystemConfigService systemConfigService;
    private final com.auction.order.service.OrderService orderService;
    private final com.auction.user.service.AccountBanService accountBanService;

    @Autowired(required = false)
    private WalletFacade walletFacade;

    @Autowired(required = false)
    private ProxyBidRepository proxyBidRepository;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Autowired(required = false)
    private ReportExportService reportExportService;

    @GetMapping("/export/excel")
    public ResponseEntity<byte[]> exportExcel() {
        if (reportExportService == null) {
            return ResponseEntity.status(503).body(new byte[0]);
        }
        byte[] data = reportExportService.exportExcel();
        String filename = "bao-cao-he-thong-dau-gia.xlsx";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(data);
    }

    @GetMapping("/export/pdf")
    public ResponseEntity<byte[]> exportPdf() {
        if (reportExportService == null) {
            return ResponseEntity.status(503).body(new byte[0]);
        }
        byte[] data = reportExportService.exportPdf();
        String filename = "bao-cao-he-thong-dau-gia.pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(data);
    }

    public AdminController(
            UserRepository userRepository,
            AuctionRepository auctionRepository,
            ItemRepository itemRepository,
            ItemImageRepository itemImageRepository,
            CategoryRepository categoryRepository,
            OrderRepository orderRepository,
            WalletRepository walletRepository,
            AuditLogRepository auditLogRepository,
            AuditLogFacade auditLogFacade,
            NotificationFacade notificationFacade,
            ComplaintService complaintService,
            SystemConfigService systemConfigService,
            com.auction.order.service.OrderService orderService,
            com.auction.user.service.AccountBanService accountBanService) {
        this.userRepository = userRepository;
        this.auctionRepository = auctionRepository;
        this.itemRepository = itemRepository;
        this.itemImageRepository = itemImageRepository;
        this.categoryRepository = categoryRepository;
        this.orderRepository = orderRepository;
        this.walletRepository = walletRepository;
        this.auditLogRepository = auditLogRepository;
        this.auditLogFacade = auditLogFacade;
        this.notificationFacade = notificationFacade;
        this.complaintService = complaintService;
        this.systemConfigService = systemConfigService;
        this.orderService = orderService;
        this.accountBanService = accountBanService;
    }

    public static class AdminAuctionRow {
        private Long id;
        private Long itemId;
        private Long categoryId;
        private String itemTitle;
        private String itemDescription;
        private String itemImageUrl;
        private String categoryName;
        private String itemCondition;
        private String sellerUsername;
        private long startingPrice;
        private long stepPrice;
        private long currentPrice;
        private Long reservePrice;
        private Long buyItNowPrice;
        private boolean reserveMet;
        private int bidCount;
        private AuctionStatus status;
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private String rejectionReason;
        private String suggestedStartInput;
        private int suggestedDurationHours;
        private String conflictHint;

        public Long getId() { return id; }
        public Long getItemId() { return itemId; }
        public Long getCategoryId() { return categoryId; }
        public String getItemTitle() { return itemTitle; }
        public String getItemDescription() { return itemDescription; }
        public String getItemImageUrl() { return itemImageUrl; }
        public String getCategoryName() { return categoryName; }
        public String getItemCondition() { return itemCondition; }
        public String getSellerUsername() { return sellerUsername; }
        public long getStartingPrice() { return startingPrice; }
        public long getStepPrice() { return stepPrice; }
        public long getCurrentPrice() { return currentPrice; }
        public Long getReservePrice() { return reservePrice; }
        public Long getBuyItNowPrice() { return buyItNowPrice; }
        public boolean isReserveMet() { return reserveMet; }
        public int getBidCount() { return bidCount; }
        public AuctionStatus getStatus() { return status; }
        public LocalDateTime getStartTime() { return startTime; }
        public LocalDateTime getEndTime() { return endTime; }
        public String getRejectionReason() { return rejectionReason; }
        public String getSuggestedStartInput() { return suggestedStartInput; }
        public int getSuggestedDurationHours() { return suggestedDurationHours; }
        public String getConflictHint() { return conflictHint; }
    }

    public static class AdminItemRow {
        private Long id;
        private String title;
        private String imageUrl;
        private String categoryName;
        private String conditionName;
        private String sellerUsername;
        private int auctionCount;
        private String latestAuctionStatus;
        private Long latestAuctionId;
        private LocalDateTime createdAt;
        private String suggestedStartInput;
        private boolean canDelete;

        public Long getId() { return id; }
        public String getTitle() { return title; }
        public String getImageUrl() { return imageUrl; }
        public String getCategoryName() { return categoryName; }
        public String getConditionName() { return conditionName; }
        public String getSellerUsername() { return sellerUsername; }
        public int getAuctionCount() { return auctionCount; }
        public String getLatestAuctionStatus() { return latestAuctionStatus; }
        public Long getLatestAuctionId() { return latestAuctionId; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public String getSuggestedStartInput() { return suggestedStartInput; }
        public boolean isCanDelete() { return canDelete; }
    }

    public static class AdminOrderRow {
        private Long id;
        private Long auctionId;
        private String itemTitle;
        private String itemImageUrl;
        private String buyerUsername;
        private boolean buyerBanned;
        private String sellerUsername;
        private String purchaseType;
        private long finalPrice;
        private long shippingFee;
        private boolean shippingFeeConfirmed;
        private long totalAmount;
        private String shippingAddress;
        private String status;
        private LocalDateTime paymentDeadline;
        private LocalDateTime createdAt;

        public Long getId() { return id; }
        public Long getAuctionId() { return auctionId; }
        public String getItemTitle() { return itemTitle; }
        public String getItemImageUrl() { return itemImageUrl; }
        public String getBuyerUsername() { return buyerUsername; }
        public boolean isBuyerBanned() { return buyerBanned; }
        public String getSellerUsername() { return sellerUsername; }
        public String getPurchaseType() { return purchaseType; }
        public long getFinalPrice() { return finalPrice; }
        public long getShippingFee() { return shippingFee; }
        public boolean isShippingFeeConfirmed() { return shippingFeeConfirmed; }
        public long getTotalAmount() { return totalAmount; }
        public String getShippingAddress() { return shippingAddress; }
        public String getStatus() { return status; }
        public LocalDateTime getPaymentDeadline() { return paymentDeadline; }
        public LocalDateTime getCreatedAt() { return createdAt; }
    }

    @GetMapping({"", "/", "/dashboard"})
    @Transactional(readOnly = true)
    public String dashboard(Model model) {
        LocalDateTime now = LocalDateTime.now();

        long totalUsers = userRepository.count();
        long totalOrders = orderRepository.count();
        long systemRevenue = walletRepository.findByWalletType(WalletType.SYSTEM_REVENUE)
                .map(Wallet::getAvailableBalance).orElse(0L);

        List<User> users = userRepository.findAll(Sort.by(Sort.Direction.DESC, "id"));
        Map<Long, String> userMap = users.stream()
                .collect(Collectors.toMap(User::getId, User::getUsername, (a, b) -> a));

        List<Category> categories = categoryRepository.findAll(Sort.by(Sort.Direction.ASC, "displayOrder", "id"));
        Map<Long, String> catMap = categories.stream()
                .collect(Collectors.toMap(Category::getId, Category::getName, (a, b) -> a));

        List<Item> allItems = itemRepository.findAll(Sort.by(Sort.Direction.DESC, "id"));
        Map<Long, Item> itemMap = allItems.stream()
                .collect(Collectors.toMap(Item::getId, i -> i, (a, b) -> a));

        Map<Long, List<String>> itemExtraImagesMap = new HashMap<>();
        for (Item item : allItems) {
            List<String> urls = itemImageRepository.findByItemIdOrderByDisplayOrderAsc(item.getId())
                    .stream().map(ItemImage::getImageUrl).collect(Collectors.toList());
            itemExtraImagesMap.put(item.getId(), urls);
        }

        List<Auction> allAuctions = auctionRepository.findAll(Sort.by(Sort.Direction.DESC, "id"));
        Map<Long, List<Auction>> auctionsByItem = allAuctions.stream()
                .collect(Collectors.groupingBy(Auction::getItemId));

        // Danh sách các phiên đang chiếm lịch trên sàn (ACTIVE hoặc SCHEDULED chưa hết hạn)
        List<Auction> scheduledOrActive = allAuctions.stream()
                .filter(a -> (a.getStatus() == AuctionStatus.ACTIVE || a.getStatus() == AuctionStatus.SCHEDULED)
                        && a.getEndTime() != null && a.getEndTime().isAfter(now))
                .sorted(Comparator.comparing(Auction::getStartTime))
                .collect(Collectors.toList());

        List<AdminAuctionRow> pendingRows = new ArrayList<>();
        List<AdminAuctionRow> auctionRows = new ArrayList<>();
        List<AdminAuctionRow> activeScheduleRows = new ArrayList<>();

        for (Auction a : allAuctions) {
            Item item = itemMap.get(a.getItemId());
            AdminAuctionRow row = buildAuctionRow(a, item, catMap, userMap, itemExtraImagesMap, scheduledOrActive, now);
            auctionRows.add(row);
            if (a.getStatus() == AuctionStatus.PENDING_APPROVAL) {
                pendingRows.add(row);
            }
            if ((a.getStatus() == AuctionStatus.ACTIVE || a.getStatus() == AuctionStatus.SCHEDULED)
                    && a.getEndTime() != null && a.getEndTime().isAfter(now)) {
                activeScheduleRows.add(row);
            }
        }
        activeScheduleRows.sort(Comparator.comparing(AdminAuctionRow::getStartTime));

        List<AdminItemRow> itemRows = new ArrayList<>();
        for (Item item : allItems) {
            List<Auction> itemAucs = auctionsByItem.getOrDefault(item.getId(), Collections.emptyList());
            AdminItemRow r = new AdminItemRow();
            r.id = item.getId();
            r.title = item.getTitle();
            List<String> extras = itemExtraImagesMap.getOrDefault(item.getId(), Collections.emptyList());
            r.imageUrl = ItemResponseDto.resolvePrimaryImage(item.getMainImageUrl(), extras);
            r.categoryName = catMap.getOrDefault(item.getCategoryId(), "Khác");
            r.conditionName = item.getItemCondition() != null ? item.getItemCondition().getDisplayName() : "";
            r.sellerUsername = userMap.getOrDefault(item.getSellerId(), "user#" + item.getSellerId());
            r.auctionCount = itemAucs.size();
            boolean anyBids = itemAucs.stream().anyMatch(a -> a.getBidCount() > 0 || a.getStatus() == AuctionStatus.ENDED_SOLD);
            r.canDelete = !anyBids;
            LocalDateTime freeStart = computeNextNonOverlappingStart(now, 24, item.getCategoryId(), item, scheduledOrActive, -1L);
            r.suggestedStartInput = freeStart.withSecond(0).withNano(0).format(HTML_DT_LOCAL);
            r.latestAuctionId = itemAucs.isEmpty() ? null : itemAucs.get(0).getId();
            r.latestAuctionStatus = itemAucs.isEmpty() ? "CHƯA GỬI ĐẤU GIÁ" : itemAucs.get(0).getStatus().name();
            r.createdAt = item.getCreatedAt();
            itemRows.add(r);
        }

        long totalItems = itemRows.size();
        long totalAuctions = auctionRows.size();

        Map<Long, Auction> auctionMap = allAuctions.stream()
                .collect(Collectors.toMap(Auction::getId, a -> a, (a, b) -> a));
        Map<Long, User> userObjMap = users.stream()
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));
        List<Order> allOrders = orderRepository.findAll(Sort.by(Sort.Direction.DESC, "id"));
        List<AdminOrderRow> orderRows = new ArrayList<>();
        long escrowHoldingAmount = 0L;
        for (Order o : allOrders) {
            if (o.getStatus() == com.auction.order.entity.OrderStatus.PAID
                    || o.getStatus() == com.auction.order.entity.OrderStatus.SHIPPED
                    || o.getStatus() == com.auction.order.entity.OrderStatus.DELIVERED) {
                escrowHoldingAmount += o.getTotalAmount();
            }
            Auction auc = auctionMap.get(o.getAuctionId());
            Item item = auc != null ? itemMap.get(auc.getItemId()) : null;
            List<String> extras = item != null ? itemExtraImagesMap.getOrDefault(item.getId(), Collections.emptyList()) : Collections.emptyList();
            User buyerObj = userObjMap.get(o.getBuyerId());
            String addr = o.getShippingAddress();
            if ((addr == null || addr.isBlank()) && buyerObj != null) {
                addr = buyerObj.getShippingAddress();
            }
            AdminOrderRow orow = new AdminOrderRow();
            orow.id = o.getId();
            orow.auctionId = o.getAuctionId();
            orow.itemTitle = item != null ? item.getTitle() : ("Phiên #" + o.getAuctionId());
            orow.itemImageUrl = item != null ? ItemResponseDto.resolvePrimaryImage(item.getMainImageUrl(), extras) : null;
            orow.buyerUsername = userMap.getOrDefault(o.getBuyerId(), "user#" + o.getBuyerId());
            orow.buyerBanned = buyerObj != null && buyerObj.getStatus() == UserStatus.BANNED;
            orow.sellerUsername = userMap.getOrDefault(o.getSellerId(), "user#" + o.getSellerId());
            orow.purchaseType = o.getPurchaseType() != null ? o.getPurchaseType().name() : "";
            orow.finalPrice = o.getFinalPrice();
            orow.shippingFee = o.getShippingFee();
            orow.shippingFeeConfirmed = o.isShippingFeeConfirmed();
            orow.totalAmount = o.getTotalAmount();
            orow.shippingAddress = addr;
            orow.status = o.getStatus() != null ? o.getStatus().name() : "";
            orow.paymentDeadline = o.getPaymentDeadline();
            orow.createdAt = o.getCreatedAt();
            orderRows.add(orow);
        }

        List<Complaint> pendingComplaints = complaintService.getPendingComplaints();
        List<AuditLog> auditLogs = auditLogRepository.findTop50ByOrderByCreatedAtDesc();

        model.addAttribute("totalUsers", totalUsers);
        model.addAttribute("totalAuctions", totalAuctions);
        model.addAttribute("totalItems", totalItems);
        model.addAttribute("totalOrders", totalOrders);
        model.addAttribute("pendingCount", pendingRows.size());
        model.addAttribute("systemRevenue", systemRevenue);
        model.addAttribute("escrowHoldingAmount", escrowHoldingAmount);

        Map<Long, Long> categoryItemCounts = allItems.stream()
                .filter(i -> i.getCategoryId() != null)
                .collect(Collectors.groupingBy(Item::getCategoryId, Collectors.counting()));

        model.addAttribute("pendingRows", pendingRows);
        model.addAttribute("activeScheduleRows", activeScheduleRows);
        model.addAttribute("auctionRows", auctionRows);
        model.addAttribute("itemRows", itemRows);
        model.addAttribute("orderRows", orderRows);
        model.addAttribute("users", users);
        model.addAttribute("complaints", pendingComplaints);
        model.addAttribute("categories", categories);
        model.addAttribute("categoryItemCounts", categoryItemCounts);
        model.addAttribute("auditLogs", auditLogs);

        model.addAttribute("platformFeePercent", systemConfigService.getPlatformFeePercent());
        model.addAttribute("paymentDeadlineHours", systemConfigService.getPaymentDeadlineHours());
        model.addAttribute("maxUnpaidStrikes", systemConfigService.getMaxUnpaidStrikes());

        return "admin/dashboard";
    }

    private AdminAuctionRow buildAuctionRow(
            Auction a,
            Item item,
            Map<Long, String> catMap,
            Map<Long, String> userMap,
            Map<Long, List<String>> itemExtraImagesMap,
            List<Auction> scheduledOrActive,
            LocalDateTime now) {
        AdminAuctionRow row = new AdminAuctionRow();
        row.id = a.getId();
        row.itemId = a.getItemId();
        row.categoryId = item != null ? item.getCategoryId() : null;
        row.itemTitle = item != null ? item.getTitle() : ("Mặt hàng #" + a.getItemId());
        row.itemDescription = item != null ? item.getDescription() : "";
        List<String> extras = item != null ? itemExtraImagesMap.getOrDefault(item.getId(), Collections.emptyList()) : Collections.emptyList();
        row.itemImageUrl = item != null ? ItemResponseDto.resolvePrimaryImage(item.getMainImageUrl(), extras) : null;
        row.categoryName = (item != null && catMap.containsKey(item.getCategoryId())) ? catMap.get(item.getCategoryId()) : "Khác";
        row.itemCondition = (item != null && item.getItemCondition() != null) ? item.getItemCondition().getDisplayName() : "";
        row.sellerUsername = (item != null) ? userMap.getOrDefault(item.getSellerId(), "user#" + item.getSellerId()) : "-";
        row.startingPrice = a.getStartingPrice();
        row.stepPrice = a.getStepPrice();
        row.currentPrice = a.getCurrentPrice();
        row.reservePrice = a.getReservePrice();
        row.buyItNowPrice = a.getBuyItNowPrice();
        row.reserveMet = a.isReserveMet();
        row.bidCount = a.getBidCount();
        row.status = a.getStatus();
        row.startTime = a.getStartTime();
        row.endTime = a.getEndTime();
        row.rejectionReason = a.getRejectionReason();

        long proposedHours = 24;
        if (a.getStartTime() != null && a.getEndTime() != null) {
            long h = Duration.between(a.getStartTime(), a.getEndTime()).toHours();
            if (h >= 1 && h <= 336) {
                proposedHours = h;
            }
        }
        row.suggestedDurationHours = (int) proposedHours;

        if (a.getStatus() == AuctionStatus.PENDING_APPROVAL) {
            LocalDateTime desiredStart = (a.getStartTime() != null && a.getStartTime().isAfter(now)) ? a.getStartTime() : now;
            LocalDateTime freeSlot = computeNextNonOverlappingStart(desiredStart, (int) proposedHours, row.categoryId, item, scheduledOrActive, a.getId());
            row.suggestedStartInput = freeSlot.withSecond(0).withNano(0).format(HTML_DT_LOCAL);
            if (freeSlot.isAfter(desiredStart.plusMinutes(2))) {
                row.conflictHint = "Đã tự gợi ý khung giờ trống kế tiếp trong danh mục '" + row.categoryName + "' (" + DateTimeUtil.formatDateTime(freeSlot) + ") để không trùng với mặt hàng khác.";
            } else {
                row.conflictHint = "Khung giờ hiện tại đang trống trong danh mục '" + row.categoryName + "', có thể mở phiên ngay!";
            }
        }
        return row;
    }

    private LocalDateTime computeNextNonOverlappingStart(
            LocalDateTime candidateStart,
            int durationHours,
            Long categoryId,
            Item currentItem,
            List<Auction> scheduledOrActive,
            Long excludeAuctionId) {
        LocalDateTime start = candidateStart;
        boolean moved = true;
        int guard = 0;
        Map<Long, Long> itemCatCache = new HashMap<>();
        if (currentItem != null) {
            itemCatCache.put(currentItem.getId(), currentItem.getCategoryId());
        }

        while (moved && guard++ < 50) {
            moved = false;
            LocalDateTime end = start.plusHours(durationHours);
            for (Auction other : scheduledOrActive) {
                if (other.getId().equals(excludeAuctionId)) continue;
                Long otherCatId = itemCatCache.computeIfAbsent(other.getItemId(),
                        iid -> itemRepository.findById(iid).map(Item::getCategoryId).orElse(null));
                boolean sameCategory = (categoryId != null && categoryId.equals(otherCatId));
                boolean sameStartMinute = Math.abs(Duration.between(start, other.getStartTime()).toMinutes()) < 15;
                boolean overlapsInCategory = sameCategory && start.isBefore(other.getEndTime()) && end.isAfter(other.getStartTime());

                if (overlapsInCategory) {
                    start = other.getEndTime().plusMinutes(5);
                    moved = true;
                    break;
                } else if (sameStartMinute && !other.getStartTime().isAfter(start.plusMinutes(15))) {
                    start = other.getStartTime().plusMinutes(15);
                    moved = true;
                    break;
                }
            }
        }
        return start;
    }

    @PostMapping("/auctions/{id}/approve")
    @Transactional
    public String approveAndScheduleAuction(
            @PathVariable("id") Long auctionId,
            @RequestParam(value = "startTime", required = false) String startTimeStr,
            @RequestParam(value = "durationHours", defaultValue = "24") int durationHours,
            @RequestParam(value = "conflictPolicy", defaultValue = "SAME_CATEGORY") String conflictPolicy,
            @RequestParam(value = "autoSlot", defaultValue = "false") boolean autoSlot,
            @AuthenticationPrincipal CustomUserDetails adminDetails,
            RedirectAttributes redirectAttributes) {
        Auction auction = auctionRepository.findByIdForUpdate(auctionId).orElse(null);
        if (auction == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy phiên đấu giá #" + auctionId);
            return "redirect:/admin#pending";
        }
        if (auction.getStatus() != AuctionStatus.PENDING_APPROVAL && auction.getStatus() != AuctionStatus.REJECTED) {
            redirectAttributes.addFlashAttribute("errorMessage", "Phiên #" + auctionId + " đã được duyệt trước đó.");
            return "redirect:/admin#pending";
        }

        if (durationHours < 1) durationHours = 1;
        if (durationHours > 336) durationHours = 336;

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime chosenStart = now;
        if (startTimeStr != null && !startTimeStr.isBlank()) {
            try {
                chosenStart = LocalDateTime.parse(startTimeStr.trim());
            } catch (Exception e) {
                redirectAttributes.addFlashAttribute("errorMessage", "Định dạng thời gian bắt đầu không hợp lệ.");
                return "redirect:/admin#pending";
            }
        }
        if (chosenStart.isBefore(now.minusMinutes(2))) {
            chosenStart = now;
        }

        Item item = itemRepository.findById(auction.getItemId()).orElse(null);
        Long categoryId = item != null ? item.getCategoryId() : null;

        List<Auction> activeAndScheduled = auctionRepository.findAll().stream()
                .filter(a -> !a.getId().equals(auctionId)
                        && (a.getStatus() == AuctionStatus.ACTIVE || a.getStatus() == AuctionStatus.SCHEDULED)
                        && a.getEndTime() != null && a.getEndTime().isAfter(now))
                .sorted(Comparator.comparing(Auction::getStartTime))
                .collect(Collectors.toList());

        if (autoSlot) {
            // Tự động xếp vào khung giờ trống không trùng tiếp theo
            if ("ALL_FLOOR".equalsIgnoreCase(conflictPolicy)) {
                LocalDateTime latestEnd = activeAndScheduled.stream()
                        .map(Auction::getEndTime)
                        .max(LocalDateTime::compareTo)
                        .orElse(now);
                chosenStart = latestEnd.isAfter(chosenStart) ? latestEnd.plusMinutes(5) : chosenStart;
            } else {
                chosenStart = computeNextNonOverlappingStart(chosenStart, durationHours, categoryId, item, activeAndScheduled, auctionId);
            }
        } else if (!"ALLOW_OVERLAP".equalsIgnoreCase(conflictPolicy)) {
            LocalDateTime chosenEnd = chosenStart.plusHours(durationHours);
            for (Auction other : activeAndScheduled) {
                Item otherItem = itemRepository.findById(other.getItemId()).orElse(null);
                Long otherCatId = otherItem != null ? otherItem.getCategoryId() : null;
                boolean checkThis = "ALL_FLOOR".equalsIgnoreCase(conflictPolicy)
                        || (categoryId != null && categoryId.equals(otherCatId));

                if (checkThis && chosenStart.isBefore(other.getEndTime()) && chosenEnd.isAfter(other.getStartTime())) {
                    String otherTitle = otherItem != null ? otherItem.getTitle() : ("Phiên #" + other.getId());
                    LocalDateTime suggestedNext = other.getEndTime().plusMinutes(5);
                    redirectAttributes.addFlashAttribute("errorMessage",
                            "BỊ TRÙNG KHUNG GIỜ với Phiên #" + other.getId() + " ('" + otherTitle + "') diễn ra từ "
                                    + DateTimeUtil.formatDateTime(other.getStartTime()) + " đến "
                                    + DateTimeUtil.formatDateTime(other.getEndTime())
                                    + ". Vui lòng chọn giờ từ " + DateTimeUtil.formatDateTime(suggestedNext)
                                    + " trở đi hoặc bấm nút 'Tự Xếp Giờ Trống & Duyệt'!");
                    return "redirect:/admin#pending";
                }
            }
        }

        LocalDateTime finalEnd = chosenStart.plusHours(durationHours);
        AuctionStatus targetStatus = chosenStart.isAfter(now.plusMinutes(1))
                ? AuctionStatus.SCHEDULED
                : AuctionStatus.ACTIVE;
        if (targetStatus == AuctionStatus.ACTIVE && chosenStart.isAfter(now)) {
            chosenStart = now;
            finalEnd = chosenStart.plusHours(durationHours);
        }

        auction.setStartTime(chosenStart);
        auction.setEndTime(finalEnd);
        auction.setStatus(targetStatus);
        auction.setRejectionReason(null);
        auctionRepository.save(auction);

        if (item != null) {
            String statusNote = (targetStatus == AuctionStatus.ACTIVE)
                    ? "đã được mở đấu giá ngay trên sàn"
                    : ("đã được xếp lịch mở phiên vào lúc " + DateTimeUtil.formatDateTime(chosenStart));
            notificationFacade.sendNotification(
                    item.getSellerId(),
                    "GENERAL",
                    "Bài đấu giá #" + auctionId + " đã được Admin phê duyệt!",
                    "Mặt hàng '" + item.getTitle() + "' " + statusNote + " (kết thúc: " + DateTimeUtil.formatDateTime(finalEnd) + ").",
                    "/auctions/" + auctionId
            );
        }

        Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
        if (cacheInvalidator != null) cacheInvalidator.evictAuctionCaches();
        auditLogFacade.log("ADMIN_APPROVE_AUCTION", adminId, "Auction", auctionId,
                "Duyệt & xếp lịch phiên #" + auctionId + " [" + targetStatus + "] từ "
                        + DateTimeUtil.formatDateTime(chosenStart) + " đến " + DateTimeUtil.formatDateTime(finalEnd));

        redirectAttributes.addFlashAttribute("successMessage",
                "Đã kiểm duyệt & xếp lịch Phiên #" + auctionId + " (" + targetStatus + ": "
                        + DateTimeUtil.formatDateTime(chosenStart) + " → " + DateTimeUtil.formatDateTime(finalEnd) + ")!");
        return "redirect:/admin#pending";
    }

    @PostMapping("/auctions/{id}/reject")
    @Transactional
    public String rejectAuction(
            @PathVariable("id") Long auctionId,
            @RequestParam("rejectionReason") String rejectionReason,
            @AuthenticationPrincipal CustomUserDetails adminDetails,
            RedirectAttributes redirectAttributes) {
        Auction auction = auctionRepository.findByIdForUpdate(auctionId).orElse(null);
        if (auction == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy phiên đấu giá #" + auctionId);
            return "redirect:/admin#pending";
        }
        String cleanReason = (rejectionReason != null && !rejectionReason.isBlank())
                ? rejectionReason.trim()
                : "Mặt hàng chưa đạt yêu cầu kiểm duyệt của sàn";

        auction.setStatus(AuctionStatus.REJECTED);
        auction.setRejectionReason(cleanReason);
        auctionRepository.save(auction);
        if (cacheInvalidator != null) cacheInvalidator.evictAuctionCaches();

        Item item = itemRepository.findById(auction.getItemId()).orElse(null);
        if (item != null) {
            notificationFacade.sendNotification(
                    item.getSellerId(),
                    "GENERAL",
                    "Yêu cầu đấu giá mặt hàng '" + item.getTitle() + "' bị từ chối",
                    "Mặt hàng '" + item.getTitle() + "' chưa đạt yêu cầu kiểm duyệt. Lý do: " + cleanReason + ". Bạn có thể cập nhật lại mặt hàng và gửi duyệt lại.",
                    "/auctions/" + auctionId
            );
        }

        Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
        auditLogFacade.log("ADMIN_REJECT_AUCTION", adminId, "Auction", auctionId,
                "Admin từ chối yêu cầu mở phiên #" + auctionId + ". Lý do: " + cleanReason);

        redirectAttributes.addFlashAttribute("successMessage", "Đã từ chối yêu cầu mở phiên #" + auctionId + " và gửi lý do cho người bán.");
        return "redirect:/admin#pending";
    }

    /**
     * Tích hợp kiểm duyệt & lên lịch mở phiên trực tiếp từ Mặt Hàng (kể cả mặt hàng chưa tạo bản ghi Auction).
     */
    @PostMapping("/items/{id}/approve-schedule")
    @Transactional
    public String approveAndScheduleFromItem(
            @PathVariable("id") Long itemId,
            @RequestParam(value = "startingPrice", defaultValue = "100000") long startingPrice,
            @RequestParam(value = "stepPrice", defaultValue = "10000") long stepPrice,
            @RequestParam(value = "startTime", required = false) String startTimeStr,
            @RequestParam(value = "durationHours", defaultValue = "24") int durationHours,
            @RequestParam(value = "conflictPolicy", defaultValue = "SAME_CATEGORY") String conflictPolicy,
            @RequestParam(value = "autoSlot", defaultValue = "false") boolean autoSlot,
            @AuthenticationPrincipal CustomUserDetails adminDetails,
            RedirectAttributes redirectAttributes) {
        Item item = itemRepository.findByIdForUpdate(itemId).orElse(null);
        if (item == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy mặt hàng #" + itemId);
            return "redirect:/admin#items";
        }

        List<Auction> existing = auctionRepository.findByItemIdOrderByCreatedAtDesc(itemId);
        Auction targetAuction = existing.stream()
                .filter(a -> a.getStatus() == AuctionStatus.PENDING_APPROVAL || a.getStatus() == AuctionStatus.REJECTED)
                .findFirst()
                .orElse(null);

        boolean alreadyRunning = existing.stream()
                .anyMatch(a -> a.getStatus() == AuctionStatus.ACTIVE || a.getStatus() == AuctionStatus.SCHEDULED);
        if (alreadyRunning && targetAuction == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Mặt hàng #" + itemId + " hiện đang có phiên đấu giá hoạt động hoặc đã lên lịch.");
            return "redirect:/admin#items";
        }

        if (targetAuction == null) {
            if (startingPrice <= 0) {
                redirectAttributes.addFlashAttribute("errorMessage", "Giá khởi điểm phải lớn hơn 0.");
                return "redirect:/admin#items";
            }
            targetAuction = new Auction();
            targetAuction.setItemId(item.getId());
            targetAuction.setStartingPrice(startingPrice);
            long resolvedStep = (stepPrice > 0)
                    ? stepPrice
                    : com.auction.common.util.MoneyUtil.calculateBidIncrement(targetAuction.getStartingPrice());
            targetAuction.setStepPrice(resolvedStep);
            targetAuction.setCurrentPrice(Math.max(0L, startingPrice));
            targetAuction.setBidCount(0);
            targetAuction.setReserveMet(false);
            targetAuction.setStartTime(LocalDateTime.now());
            targetAuction.setEndTime(LocalDateTime.now().plusHours(Math.max(1, durationHours)));
            targetAuction.setStatus(AuctionStatus.PENDING_APPROVAL);
            targetAuction = auctionRepository.save(targetAuction);
        }

        return approveAndScheduleAuction(
                targetAuction.getId(),
                startTimeStr,
                durationHours,
                conflictPolicy,
                autoSlot,
                adminDetails,
                redirectAttributes
        ).replace("#pending", "#items");
    }

    @PostMapping("/items/{id}/delete")
    @Transactional
    public String deleteDraftOrRejectedItem(
            @PathVariable("id") Long itemId,
            @AuthenticationPrincipal CustomUserDetails adminDetails,
            RedirectAttributes redirectAttributes) {
        Item item = itemRepository.findByIdForUpdate(itemId).orElse(null);
        if (item == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy mặt hàng #" + itemId);
            return "redirect:/admin#items";
        }
        List<Auction> itemAuctions = auctionRepository.findByItemIdOrderByCreatedAtDesc(itemId);
        boolean hasProtectedHistory = itemAuctions.stream()
                .anyMatch(a -> a.getBidCount() > 0 || a.getStatus() == AuctionStatus.ENDED_SOLD);
        if (hasProtectedHistory) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không thể xóa mặt hàng đã phát sinh lượt trả giá hoặc đã bán.");
            return "redirect:/admin#items";
        }

        for (Auction a : itemAuctions) {
            auctionRepository.delete(a);
        }
        itemImageRepository.deleteByItemId(itemId);
        itemRepository.delete(item);

        Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
        auditLogFacade.log("ADMIN_DELETE_ITEM", adminId, "Item", itemId,
                "Admin xóa mặt hàng nháp/vi phạm #" + itemId + " (" + item.getTitle() + ")");

        redirectAttributes.addFlashAttribute("successMessage", "Đã xóa mặt hàng #" + itemId + " khỏi kho.");
        return "redirect:/admin#items";
    }

    @PostMapping("/auctions/{id}/cancel")
    @Transactional
    public String forceCancelAuction(@PathVariable("id") Long auctionId,
                                     @AuthenticationPrincipal CustomUserDetails adminDetails,
                                     @RequestParam(value = "reason", required = false, defaultValue = "Vi phạm quy định sàn") String reason,
                                     RedirectAttributes redirectAttributes) {
        Auction auction = auctionRepository.findByIdForUpdate(auctionId).orElse(null);
        if (auction == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy phiên đấu giá #" + auctionId);
            return "redirect:/admin#auctions";
        }
        if (auction.getStatus() != AuctionStatus.ACTIVE
                && auction.getStatus() != AuctionStatus.SCHEDULED
                && auction.getStatus() != AuctionStatus.PENDING_APPROVAL) {
            redirectAttributes.addFlashAttribute("errorMessage", "Chỉ có thể đình chỉ phiên đang chờ duyệt, đã lên lịch hoặc đang diễn ra.");
            return "redirect:/admin#auctions";
        }
        // Hoàn tiền đóng băng cho người đang dẫn đầu (nếu có) khi Admin đình chỉ phiên
        if (walletFacade != null && proxyBidRepository != null) {
            Long topBidderId = auction.getHighestBidderId();
            long frozen = proxyBidRepository.findTopByAuctionIdOrderByMaxAmountDescCreatedAtAsc(auctionId)
                    .filter(p -> topBidderId == null || p.getBidderId().equals(topBidderId))
                    .map(ProxyBid::getMaxAmount)
                    .orElse(0L);
            if (topBidderId != null && frozen > 0) {
                walletFacade.unfreezeFunds(topBidderId, frozen, "ADMIN_CANCEL_RELEASE_" + auctionId + "_" + System.nanoTime());
            }
        }

        auction.setStatus(AuctionStatus.CANCELED);
        auction.setRejectionReason(reason);
        auctionRepository.save(auction);
        if (cacheInvalidator != null) cacheInvalidator.evictAuctionCaches();

        Item item = itemRepository.findById(auction.getItemId()).orElse(null);
        if (item != null) {
            notificationFacade.sendNotification(item.getSellerId(), "GENERAL",
                    "Phiên đấu giá #" + auctionId + " đã bị quản trị viên đình chỉ",
                    "Phiên đấu giá mặt hàng '" + item.getTitle() + "' đã bị Admin đình chỉ. Lý do: " + reason,
                    "/auctions/" + auctionId);
        }

        Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
        auditLogFacade.log("ADMIN_CANCEL_AUCTION", adminId, "Auction", auctionId,
                "Admin đình chỉ phiên đấu giá #" + auctionId + ". Lý do: " + reason);

        redirectAttributes.addFlashAttribute("successMessage", "Đã đình chỉ phiên đấu giá #" + auctionId);
        return "redirect:/admin#auctions";
    }

    @PostMapping("/categories")
    @Transactional
    public String createCategory(@RequestParam("name") String name,
                                 @RequestParam(value = "displayOrder", defaultValue = "0") int displayOrder,
                                 @AuthenticationPrincipal CustomUserDetails adminDetails,
                                 RedirectAttributes redirectAttributes) {
        if (name == null || name.isBlank()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Tên danh mục không được để trống.");
            return "redirect:/admin#categories";
        }
        String trimmed = name.trim();
        String baseSlug = toSlug(trimmed);
        String slug = baseSlug;
        int suffix = 1;
        while (categoryRepository.findBySlug(slug).isPresent()) {
            slug = baseSlug + "-" + (suffix++);
        }

        Category c = new Category();
        c.setName(trimmed);
        c.setSlug(slug);
        c.setDisplayOrder(displayOrder);
        Category saved = categoryRepository.save(c);

        Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
        if (cacheInvalidator != null) cacheInvalidator.evictCategories();
        auditLogFacade.log("CATEGORY_CREATED", adminId, "Category", saved.getId(),
                "Admin thêm danh mục mới: " + trimmed);

        redirectAttributes.addFlashAttribute("successMessage", "Đã thêm danh mục '" + trimmed + "' thành công!");
        return "redirect:/admin#categories";
    }

    @PostMapping("/categories/{id}/update")
    @Transactional
    public String updateCategory(@PathVariable("id") Long id,
                                 @RequestParam("name") String name,
                                 @RequestParam(value = "displayOrder", defaultValue = "0") int displayOrder,
                                 @AuthenticationPrincipal CustomUserDetails adminDetails,
                                 RedirectAttributes redirectAttributes) {
        Category c = categoryRepository.findById(id).orElse(null);
        if (c == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy danh mục #" + id);
            return "redirect:/admin#categories";
        }
        if (name != null && !name.isBlank()) {
            c.setName(name.trim());
        }
        c.setDisplayOrder(displayOrder);
        categoryRepository.save(c);

        Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
        if (cacheInvalidator != null) cacheInvalidator.evictCategories();
        auditLogFacade.log("CATEGORY_UPDATED", adminId, "Category", id,
                "Admin cập nhật danh mục #" + id + ": " + c.getName());

        redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật danh mục #" + id);
        return "redirect:/admin#categories";
    }

    @PostMapping("/categories/{id}/delete")
    @Transactional
    public String deleteCategory(@PathVariable("id") Long id,
                                 @AuthenticationPrincipal CustomUserDetails adminDetails,
                                 RedirectAttributes redirectAttributes) {
        Category c = categoryRepository.findById(id).orElse(null);
        if (c == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Không tìm thấy danh mục #" + id);
            return "redirect:/admin#categories";
        }
        String deletedName = c.getName();
        List<Item> itemsInCat = itemRepository.findByCategoryIdOrderByCreatedAtDesc(id);
        String reassignedMsg = "";
        if (!itemsInCat.isEmpty()) {
            Category fallback = categoryRepository.findBySlug("khac")
                    .filter(cat -> !cat.getId().equals(id))
                    .orElseGet(() -> categoryRepository.findAll(Sort.by(Sort.Direction.ASC, "displayOrder", "id"))
                            .stream()
                            .filter(cat -> !cat.getId().equals(id))
                            .findFirst()
                            .orElseGet(() -> {
                                Category other = new Category();
                                other.setName("Danh Mục Khác");
                                other.setSlug("khac-" + System.currentTimeMillis());
                                other.setDisplayOrder(999);
                                return categoryRepository.save(other);
                            }));
            for (Item it : itemsInCat) {
                it.setCategoryId(fallback.getId());
            }
            itemRepository.saveAll(itemsInCat);
            reassignedMsg = " (đã chuyển " + itemsInCat.size() + " mặt hàng sang '" + fallback.getName() + "')";
        }

        categoryRepository.delete(c);

        Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
        if (cacheInvalidator != null) cacheInvalidator.evictCategories();
        auditLogFacade.log("CATEGORY_DELETED", adminId, "Category", id,
                "Admin xóa danh mục #" + id + ": " + deletedName + reassignedMsg);

        redirectAttributes.addFlashAttribute("successMessage",
                "Đã xóa danh mục '" + deletedName + "' thành công!" + reassignedMsg);
        return "redirect:/admin#categories";
    }

    @PostMapping("/configs")
    @Transactional
    public String updateSystemConfigs(@RequestParam("platformFeePercent") int platformFeePercent,
                                      @RequestParam("paymentDeadlineHours") int paymentDeadlineHours,
                                      @RequestParam("maxUnpaidStrikes") int maxUnpaidStrikes,
                                      @AuthenticationPrincipal CustomUserDetails adminDetails,
                                      RedirectAttributes redirectAttributes) {
        if (platformFeePercent < 0 || platformFeePercent > 50) {
            redirectAttributes.addFlashAttribute("errorMessage", "Phí dịch vụ sàn phải nằm trong khoảng 0% - 50%.");
            return "redirect:/admin#configs";
        }
        if (paymentDeadlineHours < 1 || paymentDeadlineHours > 720) {
            redirectAttributes.addFlashAttribute("errorMessage", "Hạn thanh toán đơn hàng phải từ 1 đến 720 giờ.");
            return "redirect:/admin#configs";
        }
        if (maxUnpaidStrikes < 1 || maxUnpaidStrikes > 20) {
            redirectAttributes.addFlashAttribute("errorMessage", "Số gậy vi phạm tối đa phải từ 1 đến 20.");
            return "redirect:/admin#configs";
        }

        systemConfigService.updateConfig("platform_fee_percent", String.valueOf(platformFeePercent),
                "Phần trăm phí hoa hồng dịch vụ sàn thu khi hoàn tất đơn hàng");
        systemConfigService.updateConfig("payment_deadline_hours", String.valueOf(paymentDeadlineHours),
                "Thời hạn thanh toán tối đa cho người thắng đấu giá (giờ)");
        systemConfigService.updateConfig("max_unpaid_strikes", String.valueOf(maxUnpaidStrikes),
                "Số gậy bùng hàng tối đa trước khi tự động khóa tài khoản");

        Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
        auditLogFacade.log("SYSTEM_CONFIG_UPDATED", adminId, "SystemConfig", 0L,
                "Cập nhật phí sàn=" + platformFeePercent + "%, hạn thanh toán=" + paymentDeadlineHours + "h, gậy tối đa=" + maxUnpaidStrikes);

        redirectAttributes.addFlashAttribute("successMessage", "Đã lưu cấu hình tham số hệ thống thành công!");
        return "redirect:/admin#configs";
    }

    @PostMapping("/users/{id}/status")
    public String changeUserStatus(@PathVariable("id") Long userId,
                                   @RequestParam("status") UserStatus status,
                                   @AuthenticationPrincipal CustomUserDetails adminDetails,
                                   RedirectAttributes redirectAttributes) {
        try {
            Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
            accountBanService.changeUserStatus(userId, status, adminId);
            if (status == UserStatus.BANNED) {
                redirectAttributes.addFlashAttribute("successMessage",
                        "Đã khóa vĩnh viễn tài khoản #" + userId + " và dọn dẹp các phiên đấu giá / đơn hàng liên quan.");
            } else if (status == UserStatus.RESTRICTED_BIDDING) {
                redirectAttributes.addFlashAttribute("successMessage",
                        "Đã chuyển tài khoản #" + userId + " sang trạng thái RESTRICTED_BIDDING (hạn chế đấu giá).");
            } else {
                redirectAttributes.addFlashAttribute("successMessage",
                        "Đã kích hoạt tài khoản #" + userId + " (ACTIVE).");
            }
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin#users";
    }

    @PostMapping("/users/{id}/ban")
    public String banUser(@PathVariable("id") Long userId,
                          @AuthenticationPrincipal CustomUserDetails adminDetails,
                          RedirectAttributes redirectAttributes) {
        try {
            Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
            accountBanService.changeUserStatus(userId, UserStatus.BANNED, adminId);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã khóa vĩnh viễn tài khoản #" + userId + " và dọn dẹp các phiên đấu giá / đơn hàng liên quan.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin#users";
    }

    @PostMapping("/users/{id}/unban")
    public String unbanUser(@PathVariable("id") Long userId,
                            @AuthenticationPrincipal CustomUserDetails adminDetails,
                            RedirectAttributes redirectAttributes) {
        try {
            Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
            accountBanService.changeUserStatus(userId, UserStatus.ACTIVE, adminId);
            redirectAttributes.addFlashAttribute("successMessage", "Đã kích hoạt lại tài khoản #" + userId);
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin#users";
    }

    @PostMapping("/orders/{id}/shipping-fee")
    public String setOrderShippingFee(@PathVariable("id") Long orderId,
                                      @RequestParam("shippingFee") long shippingFee,
                                      @RequestParam(value = "redirectToOrder", defaultValue = "false") boolean redirectToOrder,
                                      @AuthenticationPrincipal CustomUserDetails adminDetails,
                                      RedirectAttributes redirectAttributes) {
        try {
            Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
            orderService.setShippingFeeByAdmin(orderId, adminId, shippingFee);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã ấn định phí vận chuyển " + com.auction.common.util.MoneyUtil.formatVnd(shippingFee)
                            + " cho đơn #" + orderId + " và gửi thông báo tới Người bán & Người mua!");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return redirectToOrder ? ("redirect:/orders/" + orderId) : "redirect:/admin#orders";
    }

    @PostMapping("/orders/{id}/refund-banned-buyer")
    public String refundBannedBuyerOrder(@PathVariable("id") Long orderId,
                                         @AuthenticationPrincipal CustomUserDetails adminDetails,
                                         RedirectAttributes redirectAttributes) {
        try {
            Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
            accountBanService.adminRefundOrderForBannedBuyer(orderId, adminId);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã hủy đơn #" + orderId + ", hoàn 100% tiền cho người mua và mở quyền Relist cho người bán!");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin#orders";
    }

    @PostMapping("/orders/{id}/payout")
    public String adminReleaseOrderPayout(@PathVariable("id") Long orderId,
                                          @RequestParam(value = "redirectToOrder", defaultValue = "false") boolean redirectToOrder,
                                          @AuthenticationPrincipal CustomUserDetails adminDetails,
                                          RedirectAttributes redirectAttributes) {
        try {
            Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
            orderService.adminReleasePayout(orderId, adminId);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã hoàn tất giải ngân gộp (Tiền hàng + Phí vận chuyển) từ quỹ bảo chứng Admin về Ví Người bán cho đơn #" + orderId + "!");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return redirectToOrder ? ("redirect:/orders/" + orderId) : "redirect:/admin#orders";
    }

    @PostMapping("/complaints/{id}/resolve")
    public String resolveComplaint(@PathVariable("id") Long complaintId,
                                   @AuthenticationPrincipal CustomUserDetails adminDetails,
                                   @RequestParam("resolutionNote") String note,
                                   @RequestParam(value = "refundBuyer", defaultValue = "false") boolean refundBuyer,
                                   RedirectAttributes redirectAttributes) {
        Long adminId = adminDetails != null ? adminDetails.getId() : 0L;
        try {
            complaintService.resolveComplaint(complaintId, adminId, note, refundBuyer);
            redirectAttributes.addFlashAttribute("successMessage", "Đã xử lý khiếu nại #" + complaintId);
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/admin#complaints";
    }

    private String toSlug(String input) {
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd').replace('Đ', 'D')
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        return normalized.isEmpty() ? ("cat-" + System.currentTimeMillis()) : normalized;
    }
}
