# 📑 HỒ SƠ ĐẶC TẢ & THIẾT KẾ PHẦN MỀM (`docs/`)

> **Dự án:** Hệ Thống Đấu Giá Trực Tuyến Tự Động (`PROJECT_1` — Online Auction System)  
> **Môn học:** Phát Triển Phần Mềm Hướng Đối Tượng (OOAD / PTPMHĐT)

---

## 📂 DANH MỤC HỒ SƠ ĐẶC TẢ KỸ THUẬT

Thư mục `docs/` chỉ lưu trữ **hồ sơ đặc tả yêu cầu và thiết kế kiến trúc phần mềm chuẩn**:

| Tên File | Loại Tài Liệu | Mục Đích Sử Dụng |
| :--- | :--- | :--- |
| [**SRS.md**](./SRS.md) | **Đặc tả Yêu Cầu Phần Mềm (SRS)** | Tài liệu trung tâm: Quy tắc nghiệp vụ cốt lõi, Yêu cầu chức năng theo vai trò (FR), Use Cases và Yêu cầu phi chức năng (NFR). |
| [**ERD.md**](./ERD.md) | **Thiết Kế Cơ Sở Dữ Liệu (ERD)** | Quy ước thiết kế CSDL tài chính, sơ đồ thực thể liên kết Mermaid và danh mục 15 bảng chuẩn hóa (Flyway `V1`–`V4`). |
| [**USE_CASES.md**](./USE_CASES.md) | **Đặc Tả Ca Sử Dụng (Use Cases)** | Phân quyền tác nhân (Guest, `ROLE_USER` kiêm Buyer/Seller, `ROLE_ADMIN`, Scheduler) và kịch bản các Use Case trọng tâm. |
| [**SEQUENCES.md**](./SEQUENCES.md) | **Sơ Đồ Tuần Tự (Sequence Diagrams)** | Sơ đồ tuần tự thể hiện ranh giới `@Transactional`, khóa bi quan `FOR UPDATE` và WebSocket STOMP. |
| [**STATE_MACHINES.md**](./STATE_MACHINES.md) | **Sơ Đồ Chuyển Trạng Thái** | Đặc tả máy trạng thái của Phiên đấu giá (`PENDING_APPROVAL` → `SCHEDULED`/`ACTIVE` → `ENDED_*`), Đơn hàng, Ví, Khiếu nại và Người dùng. |
| [**BUSINESS_RULES.md**](./BUSINESS_RULES.md) | **Ma Trận Quy Tắc Nghiệp Vụ & Scheduler** | Ánh xạ từng mã quy tắc nghiệp vụ (`BR-01` → `BR-25`) và tác vụ lập lịch tự động tới đúng Module/Class trong mã nguồn. |
| [**API_MAP.md**](./API_MAP.md) | **Bản Đồ Đặc Tả Endpoint / API** | Danh mục các Web Endpoints và RESTful API theo từng phân hệ. |
| [**MODULE_INTERFACES.md**](./MODULE_INTERFACES.md) | **Giao Diện Liên Module (Facade)** | Đặc tả các hợp đồng giao tiếp Facade giữa 12 module trong kiến trúc Modular Monolith. |
| [**DECISIONS.md**](./DECISIONS.md) | **Nhật Ký Quyết Định Thiết Kế (ADR)** | Ghi nhận 14 quyết định kiến trúc và nghiệp vụ đã chốt cho toàn hệ thống. |
| [**PLAN.md**](./PLAN.md) | **Kế Hoạch Phát Triển Dự Án** | Lộ trình phân rã và triển khai từng phân hệ chức năng. |
| [**PROJECT_CONTEXT.md**](./PROJECT_CONTEXT.md) | **Ngữ Cảnh Công Nghệ & Quy Ước Code** | Tóm tắt stack công nghệ, cấu hình CSDL và quy tắc lập trình thống nhất. |
| [**PROGRESS_LOG.md**](./PROGRESS_LOG.md) | **Nhật Ký Tiến Độ Thực Hiện** | Lịch sử hoàn thiện từng module và kết quả kiểm thử hệ thống. |
