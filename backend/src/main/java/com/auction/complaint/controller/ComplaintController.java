package com.auction.complaint.controller;

import com.auction.common.service.FileStorageService;
import com.auction.complaint.service.ComplaintService;
import com.auction.user.security.CustomUserDetails;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class ComplaintController {

    private final ComplaintService complaintService;
    private final FileStorageService fileStorageService;

    public ComplaintController(ComplaintService complaintService, FileStorageService fileStorageService) {
        this.complaintService = complaintService;
        this.fileStorageService = fileStorageService;
    }

    @PostMapping("/orders/{id}/complaint")
    public String submitComplaint(@PathVariable("id") Long orderId,
                                  @AuthenticationPrincipal CustomUserDetails userDetails,
                                  @RequestParam("complaintType") String complaintType,
                                  @RequestParam("reason") String reason,
                                  @RequestParam(value = "evidenceUrl", required = false) String evidenceUrl,
                                  @RequestParam(value = "evidenceFile", required = false) MultipartFile evidenceFile,
                                  RedirectAttributes redirectAttributes) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        try {
            String finalEvidence = (evidenceUrl != null && !evidenceUrl.isBlank()) ? evidenceUrl.trim() : null;
            if (finalEvidence == null && evidenceFile != null && !evidenceFile.isEmpty()) {
                finalEvidence = fileStorageService.storeImage(evidenceFile);
            }
            complaintService.fileComplaint(orderId, userDetails.getId(), complaintType, reason, finalEvidence);
            redirectAttributes.addFlashAttribute("successMessage", "Đã gửi khiếu nại thành công! Quản trị viên sẽ đối chất và xử lý sớm nhất.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/orders/" + orderId;
    }

    @PostMapping("/orders/{id}/review")
    public String submitReview(@PathVariable("id") Long orderId,
                               @AuthenticationPrincipal CustomUserDetails userDetails,
                               @RequestParam("rating") int rating,
                               @RequestParam(value = "comment", required = false) String comment,
                               RedirectAttributes redirectAttributes) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        try {
            complaintService.addReview(orderId, userDetails.getId(), rating, comment);
            redirectAttributes.addFlashAttribute("successMessage", "Cảm ơn bạn đã gửi đánh giá uy tín (" + rating + " sao)!");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/orders/" + orderId;
    }
}
