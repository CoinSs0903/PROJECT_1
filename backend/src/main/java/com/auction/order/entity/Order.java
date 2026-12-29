package com.auction.order.entity;

import com.auction.common.entity.BaseEntity;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "orders")
public class Order extends BaseEntity {

    @Column(name = "auction_id", nullable = false, unique = true)
    private Long auctionId;

    @Column(name = "buyer_id", nullable = false)
    private Long buyerId;

    @Column(name = "seller_id", nullable = false)
    private Long sellerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "purchase_type", nullable = false, length = 30)
    private PurchaseType purchaseType = PurchaseType.AUCTION_WIN;

    @Column(name = "final_price", nullable = false)
    private long finalPrice;

    @Column(name = "shipping_fee", nullable = false)
    private long shippingFee = 0L;

    @Column(name = "shipping_fee_confirmed", nullable = false)
    private boolean shippingFeeConfirmed = true;

    /** Snapshot phí sàn (%) tại thời điểm tạo đơn; dùng khi giải ngân để cấu hình mới không ảnh hưởng đơn cũ. */
    @Column(name = "platform_fee_percent")
    private Integer platformFeePercent;

    @Column(name = "total_amount", nullable = false)
    private long totalAmount;

    @Column(name = "shipping_address", columnDefinition = "TEXT")
    private String shippingAddress;

    @Column(name = "tracking_number", length = 100)
    private String trackingNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private OrderStatus status = OrderStatus.AWAITING_PAYMENT;

    @Column(name = "payment_deadline", nullable = false)
    private LocalDateTime paymentDeadline;

    @Column(name = "shipped_at")
    private LocalDateTime shippedAt;

    @Column(name = "dispute_deadline")
    private LocalDateTime disputeDeadline;

    public Order() {}

    public Long getAuctionId() {
        return auctionId;
    }

    public void setAuctionId(Long auctionId) {
        this.auctionId = auctionId;
    }

    public Long getBuyerId() {
        return buyerId;
    }

    public void setBuyerId(Long buyerId) {
        this.buyerId = buyerId;
    }

    public Long getSellerId() {
        return sellerId;
    }

    public void setSellerId(Long sellerId) {
        this.sellerId = sellerId;
    }

    public PurchaseType getPurchaseType() {
        return purchaseType;
    }

    public void setPurchaseType(PurchaseType purchaseType) {
        this.purchaseType = purchaseType;
    }

    public long getFinalPrice() {
        return finalPrice;
    }

    public void setFinalPrice(long finalPrice) {
        this.finalPrice = finalPrice;
    }

    public long getShippingFee() {
        return shippingFee;
    }

    public void setShippingFee(long shippingFee) {
        this.shippingFee = shippingFee;
    }

    public boolean isShippingFeeConfirmed() {
        return shippingFeeConfirmed;
    }

    public Integer getPlatformFeePercent() {
        return platformFeePercent;
    }

    public void setPlatformFeePercent(Integer platformFeePercent) {
        this.platformFeePercent = platformFeePercent;
    }

    public void setShippingFeeConfirmed(boolean shippingFeeConfirmed) {
        this.shippingFeeConfirmed = shippingFeeConfirmed;
    }

    public long getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(long totalAmount) {
        this.totalAmount = totalAmount;
    }

    public String getShippingAddress() {
        return shippingAddress;
    }

    public void setShippingAddress(String shippingAddress) {
        this.shippingAddress = shippingAddress;
    }

    public String getTrackingNumber() {
        return trackingNumber;
    }

    public void setTrackingNumber(String trackingNumber) {
        this.trackingNumber = trackingNumber;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }

    public LocalDateTime getPaymentDeadline() {
        return paymentDeadline;
    }

    public void setPaymentDeadline(LocalDateTime paymentDeadline) {
        this.paymentDeadline = paymentDeadline;
    }

    public LocalDateTime getShippedAt() {
        return shippedAt;
    }

    public void setShippedAt(LocalDateTime shippedAt) {
        this.shippedAt = shippedAt;
    }

    public LocalDateTime getDisputeDeadline() {
        return disputeDeadline;
    }

    public void setDisputeDeadline(LocalDateTime disputeDeadline) {
        this.disputeDeadline = disputeDeadline;
    }
}

