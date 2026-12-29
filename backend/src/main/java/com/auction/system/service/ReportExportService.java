package com.auction.system.service;

import com.auction.auction.entity.Auction;
import com.auction.auction.entity.AuctionStatus;
import com.auction.auction.repository.AuctionRepository;
import com.auction.catalog.entity.Item;
import com.auction.catalog.repository.ItemRepository;
import com.auction.order.entity.Order;
import com.auction.order.entity.OrderStatus;
import com.auction.order.repository.OrderRepository;
import com.auction.user.entity.User;
import com.auction.user.repository.UserRepository;
import com.auction.wallet.entity.Wallet;
import com.auction.wallet.entity.WalletType;
import com.auction.wallet.repository.WalletRepository;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.FontUnderline;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ReportExportService {

    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final OrderRepository orderRepository;
    private final AuctionRepository auctionRepository;
    private final ItemRepository itemRepository;
    private final UserRepository userRepository;
    private final WalletRepository walletRepository;

    public ReportExportService(OrderRepository orderRepository,
                               AuctionRepository auctionRepository,
                               ItemRepository itemRepository,
                               UserRepository userRepository,
                               WalletRepository walletRepository) {
        this.orderRepository = orderRepository;
        this.auctionRepository = auctionRepository;
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
        this.walletRepository = walletRepository;
    }

    private Map<Long, String> usernames() {
        return userRepository.findAll().stream()
                .collect(Collectors.toMap(User::getId, User::getUsername, (a, b) -> a));
    }

    private String username(Map<Long, String> map, Long id) {
        if (id == null) return "";
        return map.getOrDefault(id, "user#" + id);
    }

    private long escrowHolding(List<Order> orders) {
        return orders.stream()
                .filter(o -> o.getStatus() == OrderStatus.PAID
                        || o.getStatus() == OrderStatus.SHIPPED
                        || o.getStatus() == OrderStatus.DELIVERED)
                .mapToLong(Order::getTotalAmount)
                .sum();
    }

    private long systemRevenue() {
        return walletRepository.findByWalletType(WalletType.SYSTEM_REVENUE)
                .map(Wallet::getAvailableBalance).orElse(0L);
    }

    public byte[] exportExcel() {
        List<Order> orders = orderRepository.findAll(Sort.by(Sort.Direction.DESC, "id"));
        List<Auction> auctions = auctionRepository.findAll(Sort.by(Sort.Direction.DESC, "id"));
        Map<Long, String> users = usernames();
        Map<Long, Item> items = itemRepository.findAll().stream()
                .collect(Collectors.toMap(Item::getId, i -> i, (a, b) -> a));
        long pending = auctions.stream().filter(a -> a.getStatus() == AuctionStatus.PENDING_APPROVAL).count();

        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle headerStyle = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font headerFont = wb.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            // Sheet 1: Tổng quan
            Sheet summary = wb.createSheet("TongQuan");
            int r = 0;
            Row title = summary.createRow(r++);
            Cell tc = title.createCell(0);
            tc.setCellValue("BÁO CÁO HỆ THỐNG ĐẤU GIÁ TRỰC TUYẾN");
            CellStyle titleStyle = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font tf = wb.createFont();
            tf.setBold(true);
            tf.setFontHeightInPoints((short) 14);
            titleStyle.setFont(tf);
            tc.setCellStyle(titleStyle);
            summary.createRow(r++).createCell(0).setCellValue("Thời điểm xuất: " + LocalDateTime.now().format(DT));
            r++;
            String[][] stats = {
                    {"Chờ kiểm duyệt", String.valueOf(pending)},
                    {"Kho mặt hàng", String.valueOf(items.size())},
                    {"Tổng phiên đấu giá", String.valueOf(auctions.size())},
                    {"Tổng đơn hàng", String.valueOf(orders.size())},
                    {"Quỹ bảo chứng đang giữ (VNĐ)", String.valueOf(escrowHolding(orders))},
                    {"Doanh thu phí sàn (VNĐ)", String.valueOf(systemRevenue())}
            };
            Row sh = summary.createRow(r++);
            sh.createCell(0).setCellValue("Chỉ tiêu");
            sh.createCell(1).setCellValue("Giá trị");
            sh.getCell(0).setCellStyle(headerStyle);
            sh.getCell(1).setCellStyle(headerStyle);
            for (String[] st : stats) {
                Row row = summary.createRow(r++);
                row.createCell(0).setCellValue(st[0]);
                row.createCell(1).setCellValue(st[1]);
            }
            summary.setColumnWidth(0, 9000);
            summary.setColumnWidth(1, 6000);

            // Sheet 2: Đơn hàng
            Sheet orderSheet = wb.createSheet("DonHang");
            String[] orderHeaders = {"Mã đơn", "Mã phiên", "Mặt hàng", "Người mua", "Người bán",
                    "Giá hàng (VNĐ)", "Phí vận chuyển (VNĐ)", "Tổng tiền (VNĐ)", "Trạng thái", "Ngày tạo"};
            writeHeader(orderSheet, orderHeaders, headerStyle);
            int ro = 1;
            for (Order o : orders) {
                Auction a = auctions.stream().filter(x -> x.getId().equals(o.getAuctionId())).findFirst().orElse(null);
                Item it = a != null ? items.get(a.getItemId()) : null;
                Row row = orderSheet.createRow(ro++);
                row.createCell(0).setCellValue(o.getId());
                row.createCell(1).setCellValue(o.getAuctionId() != null ? o.getAuctionId() : 0);
                row.createCell(2).setCellValue(it != null ? it.getTitle() : "");
                row.createCell(3).setCellValue(username(users, o.getBuyerId()));
                row.createCell(4).setCellValue(username(users, o.getSellerId()));
                row.createCell(5).setCellValue(o.getFinalPrice());
                row.createCell(6).setCellValue(o.getShippingFee());
                row.createCell(7).setCellValue(o.getTotalAmount());
                row.createCell(8).setCellValue(o.getStatus() != null ? o.getStatus().name() : "");
                row.createCell(9).setCellValue(o.getCreatedAt() != null ? o.getCreatedAt().format(DT) : "");
            }
            for (int i = 0; i < orderHeaders.length; i++) orderSheet.setColumnWidth(i, 4200);

            // Sheet 3: Phiên đấu giá
            Sheet aucSheet = wb.createSheet("PhienDauGia");
            String[] aucHeaders = {"Mã phiên", "Mặt hàng", "Người bán", "Giá khởi điểm", "Bước giá",
                    "Giá hiện tại", "Giá sàn", "Mua ngay", "Lượt bid", "Trạng thái", "Bắt đầu", "Kết thúc"};
            writeHeader(aucSheet, aucHeaders, headerStyle);
            int ra = 1;
            for (Auction a : auctions) {
                Item it = items.get(a.getItemId());
                Row row = aucSheet.createRow(ra++);
                row.createCell(0).setCellValue(a.getId());
                row.createCell(1).setCellValue(it != null ? it.getTitle() : "");
                row.createCell(2).setCellValue(it != null ? username(users, it.getSellerId()) : "");
                row.createCell(3).setCellValue(a.getStartingPrice());
                row.createCell(4).setCellValue(a.getStepPrice());
                row.createCell(5).setCellValue(a.getCurrentPrice());
                row.createCell(6).setCellValue(a.getReservePrice() != null ? a.getReservePrice() : 0);
                row.createCell(7).setCellValue(a.getBuyItNowPrice() != null ? a.getBuyItNowPrice() : 0);
                row.createCell(8).setCellValue(a.getBidCount());
                row.createCell(9).setCellValue(a.getStatus() != null ? a.getStatus().name() : "");
                row.createCell(10).setCellValue(a.getStartTime() != null ? a.getStartTime().format(DT) : "");
                row.createCell(11).setCellValue(a.getEndTime() != null ? a.getEndTime().format(DT) : "");
            }
            for (int i = 0; i < aucHeaders.length; i++) aucSheet.setColumnWidth(i, 4000);

            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Không thể xuất báo cáo Excel: " + e.getMessage(), e);
        }
    }

    private void writeHeader(Sheet sheet, String[] headers, CellStyle style) {
        Row h = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            Cell c = h.createCell(i);
            c.setCellValue(headers[i]);
            c.setCellStyle(style);
        }
    }

    public byte[] exportPdf() {
        List<Order> orders = orderRepository.findAll(Sort.by(Sort.Direction.DESC, "id"));
        List<Auction> auctions = auctionRepository.findAll(Sort.by(Sort.Direction.DESC, "id"));
        Map<Long, String> users = usernames();
        Map<Long, Item> items = itemRepository.findAll().stream()
                .collect(Collectors.toMap(Item::getId, i -> i, (a, b) -> a));
        long pending = auctions.stream().filter(a -> a.getStatus() == AuctionStatus.PENDING_APPROVAL).count();

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4.rotate(), 28, 28, 28, 28);
            PdfWriter.getInstance(doc, out);
            doc.open();

            BaseFont bf = resolveBaseFont();
            Font titleFont = new Font(bf, 16, Font.BOLD);
            Font boldFont = new Font(bf, 10, Font.BOLD);
            Font normalFont = new Font(bf, 10, Font.NORMAL);
            Font smallFont = new Font(bf, 8, Font.NORMAL);

            Paragraph title = new Paragraph("BÁO CÁO HỆ THỐNG ĐẤU GIÁ TRỰC TUYẾN", titleFont);
            title.setAlignment(Element.ALIGN_CENTER);
            doc.add(title);
            Paragraph time = new Paragraph("Thời điểm xuất: " + LocalDateTime.now().format(DT), normalFont);
            time.setAlignment(Element.ALIGN_CENTER);
            time.setSpacingAfter(12);
            doc.add(time);

            PdfPTable stats = new PdfPTable(2);
            stats.setWidthPercentage(60);
            stats.setHorizontalAlignment(Element.ALIGN_LEFT);
            addKeyValue(stats, "Chờ kiểm duyệt", String.valueOf(pending), boldFont, normalFont);
            addKeyValue(stats, "Kho mặt hàng", String.valueOf(items.size()), boldFont, normalFont);
            addKeyValue(stats, "Tổng phiên đấu giá", String.valueOf(auctions.size()), boldFont, normalFont);
            addKeyValue(stats, "Tổng đơn hàng", String.valueOf(orders.size()), boldFont, normalFont);
            addKeyValue(stats, "Quỹ bảo chứng đang giữ (VNĐ)", String.valueOf(escrowHolding(orders)), boldFont, normalFont);
            addKeyValue(stats, "Doanh thu phí sàn (VNĐ)", String.valueOf(systemRevenue()), boldFont, normalFont);
            doc.add(stats);

            Paragraph orderTitle = new Paragraph("DANH SÁCH ĐƠN HÀNG", boldFont);
            orderTitle.setSpacingBefore(14);
            orderTitle.setSpacingAfter(6);
            doc.add(orderTitle);

            PdfPTable orderTable = new PdfPTable(new float[]{1.0f, 3.2f, 1.8f, 1.8f, 2.0f, 2.0f, 2.2f, 2.2f});
            orderTable.setWidthPercentage(100);
            String[] oh = {"Mã", "Mặt hàng", "Người mua", "Người bán", "Giá hàng", "Tổng tiền", "Trạng thái", "Ngày tạo"};
            for (String h : oh) addHeaderCell(orderTable, h, boldFont);
            for (Order o : orders) {
                Auction a = auctions.stream().filter(x -> x.getId().equals(o.getAuctionId())).findFirst().orElse(null);
                Item it = a != null ? items.get(a.getItemId()) : null;
                orderTable.addCell(cell("#" + o.getId(), smallFont));
                orderTable.addCell(cell(it != null ? it.getTitle() : "Phiên #" + o.getAuctionId(), smallFont));
                orderTable.addCell(cell(username(users, o.getBuyerId()), smallFont));
                orderTable.addCell(cell(username(users, o.getSellerId()), smallFont));
                orderTable.addCell(cell(String.valueOf(o.getFinalPrice()), smallFont));
                orderTable.addCell(cell(String.valueOf(o.getTotalAmount()), smallFont));
                orderTable.addCell(cell(o.getStatus() != null ? o.getStatus().name() : "", smallFont));
                orderTable.addCell(cell(o.getCreatedAt() != null ? o.getCreatedAt().format(DT) : "", smallFont));
            }
            doc.add(orderTable);

            Paragraph aucTitle = new Paragraph("DANH SÁCH PHIÊN ĐẤU GIÁ", boldFont);
            aucTitle.setSpacingBefore(14);
            aucTitle.setSpacingAfter(6);
            doc.add(aucTitle);
            PdfPTable aucTable = new PdfPTable(new float[]{0.9f, 3.5f, 1.8f, 1.8f, 1.8f, 1.5f, 2.2f, 2.2f});
            aucTable.setWidthPercentage(100);
            String[] ah = {"Mã", "Mặt hàng", "Người bán", "Giá hiện tại", "Giá sàn", "Lượt bid", "Trạng thái", "Kết thúc"};
            for (String h : ah) addHeaderCell(aucTable, h, boldFont);
            for (Auction a : auctions) {
                Item it = items.get(a.getItemId());
                aucTable.addCell(cell("#" + a.getId(), smallFont));
                aucTable.addCell(cell(it != null ? it.getTitle() : "", smallFont));
                aucTable.addCell(cell(it != null ? username(users, it.getSellerId()) : "", smallFont));
                aucTable.addCell(cell(String.valueOf(a.getCurrentPrice()), smallFont));
                aucTable.addCell(cell(a.getReservePrice() != null ? String.valueOf(a.getReservePrice()) : "-", smallFont));
                aucTable.addCell(cell(String.valueOf(a.getBidCount()), smallFont));
                aucTable.addCell(cell(a.getStatus() != null ? a.getStatus().name() : "", smallFont));
                aucTable.addCell(cell(a.getEndTime() != null ? a.getEndTime().format(DT) : "", smallFont));
            }
            doc.add(aucTable);

            doc.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Không thể xuất báo cáo PDF: " + e.getMessage(), e);
        }
    }

    private BaseFont resolveBaseFont() {
        String[] candidates = {
                "C:/Windows/Fonts/arial.ttf",
                "C:/Windows/Fonts/segoeui.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
                "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf"
        };
        for (String path : candidates) {
            try {
                if (new File(path).isFile()) {
                    return BaseFont.createFont(path, BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
                }
            } catch (Exception ignored) {
            }
        }
        try {
            return BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
        } catch (Exception e) {
            throw new IllegalStateException("Không tìm thấy font hỗ trợ xuất PDF", e);
        }
    }

    private void addKeyValue(PdfPTable table, String key, String value, Font bold, Font normal) {
        PdfPCell k = new PdfPCell(new Phrase(key, bold));
        k.setPadding(5);
        table.addCell(k);
        PdfPCell v = new PdfPCell(new Phrase(value, normal));
        v.setPadding(5);
        table.addCell(v);
    }

    private void addHeaderCell(PdfPTable table, String text, Font font) {
        PdfPCell c = new PdfPCell(new Phrase(text, font));
        c.setBackgroundColor(new java.awt.Color(220, 230, 242));
        c.setPadding(4);
        table.addCell(c);
    }

    private PdfPCell cell(String text, Font font) {
        PdfPCell c = new PdfPCell(new Phrase(text != null ? text : "", font));
        c.setPadding(4);
        return c;
    }
}
