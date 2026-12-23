package com.auction.common.exception;

import com.auction.common.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Set<ErrorCode> NOT_FOUND_CODES = EnumSet.of(
            ErrorCode.NOT_FOUND,
            ErrorCode.USER_NOT_FOUND,
            ErrorCode.WALLET_NOT_FOUND,
            ErrorCode.AUCTION_NOT_FOUND,
            ErrorCode.CATEGORY_NOT_FOUND,
            ErrorCode.ITEM_NOT_FOUND,
            ErrorCode.ORDER_NOT_FOUND
    );

    private boolean isApiRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri.startsWith("/api/") || "application/json".equals(request.getHeader("Accept"));
    }

    private boolean isNotFoundMessage(String msg) {
        if (msg == null) return false;
        String m = msg.toLowerCase(Locale.ROOT);
        return m.contains("không tìm thấy") || m.contains("không tồn tại")
                || m.contains("not found") || m.contains("does not exist");
    }

    private ModelAndView errorView(HttpStatus status, String detail) {
        ModelAndView mav = new ModelAndView("error");
        mav.setStatus(status);
        mav.addObject("status", status.value());
        mav.addObject("systemErrorDetail", detail);
        return mav;
    }

    @ExceptionHandler(AppException.class)
    public Object handleAppException(AppException ex, HttpServletRequest request, RedirectAttributes redirectAttributes) {
        ErrorCode code = ex.getErrorCode();
        boolean notFound = code != null && NOT_FOUND_CODES.contains(code) || isNotFoundMessage(ex.getMessage());
        if (isApiRequest(request)) {
            HttpStatus status = notFound ? HttpStatus.NOT_FOUND
                    : (code == ErrorCode.INTERNAL_SERVER_ERROR ? HttpStatus.INTERNAL_SERVER_ERROR : HttpStatus.BAD_REQUEST);
            return ResponseEntity.status(status).body(ApiResponse.error(code, ex.getMessage()));
        }
        if (notFound) {
            return errorView(HttpStatus.NOT_FOUND, ex.getMessage());
        }
        redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        String referer = request.getHeader("Referer");
        return "redirect:" + (referer != null ? referer : "/");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Object handleValidationException(MethodArgumentNotValidException ex, HttpServletRequest request) {
        Map<String, String> errors = new HashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.put(error.getField(), error.getDefaultMessage());
        }

        if (isApiRequest(request)) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(ApiResponse.error(ErrorCode.BAD_REQUEST, "Dữ liệu nhập không hợp lệ: " + errors));
        }

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errors);
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public Object handleBusinessException(RuntimeException ex, HttpServletRequest request) {
        String msg = ex.getMessage();
        boolean notFound = isNotFoundMessage(msg);
        if (isApiRequest(request)) {
            ApiResponse<Object> body = ApiResponse.error(
                    notFound ? ErrorCode.NOT_FOUND : ErrorCode.BAD_REQUEST, msg);
            return ResponseEntity.status(notFound ? HttpStatus.NOT_FOUND : HttpStatus.BAD_REQUEST).body(body);
        }
        if (notFound) {
            return errorView(HttpStatus.NOT_FOUND, msg);
        }
        return errorView(HttpStatus.BAD_REQUEST, msg);
    }

    @ExceptionHandler(Exception.class)
    public Object handleGeneralException(Exception ex, HttpServletRequest request) {
        Throwable root = org.springframework.core.NestedExceptionUtils.getMostSpecificCause(ex);
        String rootMsg = (root != null && root.getMessage() != null) ? root.getMessage() : ex.getMessage();
        String friendlyMsg;

        if (ex instanceof org.springframework.transaction.CannotCreateTransactionException
                || (rootMsg != null && (rootMsg.contains("Communications link failure")
                || rootMsg.contains("Connection refused")
                || rootMsg.contains("Connection is not available")))) {
            friendlyMsg = "Không thể kết nối tới cơ sở dữ liệu MySQL/MariaDB (cổng 3306). "
                    + "Vui lòng kiểm tra XAMPP Control Panel xem dịch vụ MySQL đã bấm Start chưa, "
                    + "hoặc chạy lại file start-web.bat để khởi động lại kết nối! (Chi tiết: " + rootMsg + ")";
        } else {
            friendlyMsg = "Đã có lỗi xảy ra: " + (rootMsg != null ? rootMsg : ex.getClass().getSimpleName());
        }

        if (isApiRequest(request)) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.error(ErrorCode.INTERNAL_SERVER_ERROR, friendlyMsg));
        }
        return errorView(HttpStatus.INTERNAL_SERVER_ERROR, friendlyMsg);
    }
}
