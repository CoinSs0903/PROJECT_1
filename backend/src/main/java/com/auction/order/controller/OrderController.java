package com.auction.order.controller;

import com.auction.auction.entity.Auction;
import com.auction.common.dto.ApiResponse;
import com.auction.common.exception.ErrorCode;
import com.auction.order.dto.OrderResponseDto;
import com.auction.order.entity.Order;
import com.auction.order.service.OrderService;
import com.auction.user.security.CustomUserDetails;
import com.auction.wallet.facade.WalletFacade;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

@Controller
public class OrderController {

    private final OrderService orderService;
    private final WalletFacade walletFacade;

    public OrderController(OrderService orderService, WalletFacade walletFacade) {
        this.orderService = orderService;
        this.walletFacade = walletFacade;
    }

    @GetMapping("/orders")
    public String listMyOrders(@AuthenticationPrincipal CustomUserDetails userDetails,
                               @RequestParam(value = "tab", required = false, defaultValue = "purchases") String tab,
                               Model model) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        List<OrderResponseDto> purchases = orderService.getMyPurchases(userDetails.getId());
        List<OrderResponseDto> sales = orderService.getMySales(userDetails.getId());
        model.addAttribute("purchases", purchases);
        model.addAttribute("sales", sales);
        model.addAttribute("activeTab", tab);
        return "order/index";
    }

    @GetMapping("/orders/{id}")
    public String showOrderDetail(@PathVariable("id") Long id,
                                  @AuthenticationPrincipal CustomUserDetails userDetails,
                                  Model model) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        OrderResponseDto order = orderService.getOrderDetail(id, userDetails.getId());
        boolean isAdmin = userDetails.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (!order.isBuyer() && !order.isSeller() && !isAdmin) {
            return "redirect:/orders";
        }
        long walletBalance = walletFacade.getAvailableBalance(userDetails.getId());
        long frozenBalance = walletFacade.getFrozenBalance(userDetails.getId());
        // Khoản đóng băng của đơn hiện tại sẽ được gỡ ra khi thanh toán, nên được tính vào khả năng chi trả.
        long orderFrozenAmount = Math.min(order.getFinalPrice(), frozenBalance);
        model.addAttribute("order", order);
        model.addAttribute("walletBalance", walletBalance);
        model.addAttribute("frozenBalance", frozenBalance);
        model.addAttribute("orderFrozenAmount", orderFrozenAmount);
        return "order/detail";
    }

    @PostMapping("/orders/{id}/address")
    public String updateAddress(@PathVariable("id") Long id,
                                @AuthenticationPrincipal CustomUserDetails userDetails,
                                @RequestParam("shippingAddress") String shippingAddress,
                                RedirectAttributes redirectAttributes) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        try {
            orderService.updateShippingAddressByBuyer(id, userDetails.getId(), shippingAddress);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã lưu địa chỉ nhận hàng! Admin sẽ dựa vào thông tin đơn để xác nhận phí vận chuyển.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    @PostMapping("/orders/{id}/pay")
    public String payOrder(@PathVariable("id") Long id,
                           @AuthenticationPrincipal CustomUserDetails userDetails,
                           @RequestParam("shippingAddress") String shippingAddress,
                           RedirectAttributes redirectAttributes) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        try {
            orderService.checkoutAndPay(id, userDetails.getId(), shippingAddress);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đã chuyển tổng tiền (Tiền hàng + Phí vận chuyển) cho Admin giữ bảo chứng! Admin đã thông báo cho người bán giao hàng.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    @PostMapping("/orders/{id}/ship")
    public String shipOrder(@PathVariable("id") Long id,
                            @AuthenticationPrincipal CustomUserDetails userDetails,
                            @RequestParam("trackingNumber") String trackingNumber,
                            RedirectAttributes redirectAttributes) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        try {
            orderService.shipOrder(id, userDetails.getId(), trackingNumber);
            redirectAttributes.addFlashAttribute("successMessage", "Đã xác nhận gửi hàng đi thành công!");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    @PostMapping("/orders/{id}/deliver")
    public String markDelivered(@PathVariable("id") Long id,
                                @AuthenticationPrincipal CustomUserDetails userDetails,
                                RedirectAttributes redirectAttributes) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        try {
            orderService.markOrderDelivered(id, userDetails.getId());
            redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật trạng thái: đơn hàng đang trên đường giao!");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    @PostMapping("/orders/{id}/confirm")
    public String confirmReceived(@PathVariable("id") Long id,
                                  @AuthenticationPrincipal CustomUserDetails userDetails,
                                  RedirectAttributes redirectAttributes) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        try {
            orderService.confirmReceived(id, userDetails.getId());
            redirectAttributes.addFlashAttribute("successMessage", "Xác nhận nhận hàng thành công! Đơn hàng hoàn tất và tiền đã được giải ngân cho người bán.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    @PostMapping("/auctions/{id}/relist")
    public String relist(@PathVariable("id") Long auctionId,
                         @AuthenticationPrincipal CustomUserDetails userDetails,
                         RedirectAttributes redirectAttributes) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        try {
            Auction newAuction = orderService.relistAuctionForApproval(auctionId, userDetails.getId());
            redirectAttributes.addFlashAttribute("successMessage", "Đã gửi yêu cầu mở bán lại (Relist) sang Admin để kiểm duyệt và xếp lịch!");
            return "redirect:/auctions/" + newAuction.getId();
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/items";
        }
    }
}

