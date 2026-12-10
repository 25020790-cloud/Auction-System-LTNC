# Kịch bản Kiểm thử Đầu – Cuối (E2E Test Checklist) — Auction System

## 1. Môi trường & Chuẩn bị chạy thử
- **Môi trường:** JDK 17+, Maven 3.8+, cổng mạng mặc định `8888` trống.
- **Kiểm tra build trước khi chạy:** chạy lệnh `mvn clean verify checkstyle:check` tại thư mục gốc dự án.
- **Khởi chạy hệ thống:**
  1. Chạy `ddc.server.network.AuctionServer` (Server lắng nghe tại `localhost:8888`).
  2. Mở 3 cửa sổ ứng dụng Client (`Auction-Client`): 1 tài khoản `Seller` và 2 tài khoản `Bidder` (`Bidder A`, `Bidder B`).

---

## 2. Các kịch bản kiểm thử thủ công (E2E Scenarios)

### Kịch bản 1: Đa Client tranh giá đồng thời & đồng bộ thời gian thực
1. **Seller** đăng nhập, tạo một phiên đấu giá mới trạng thái `RUNNING` với giá khởi điểm `100.0`.
2. **Bidder A** và **Bidder B** cùng đăng nhập, mở danh sách phiên đấu giá và nhìn thấy phiên vừa tạo.
3. **Bidder A** đặt giá `120.0`, ngay sau đó **Bidder B** đặt giá `150.0` (và thử đặt giá thấp hơn `130.0` để kiểm tra chặn bid không hợp lệ).
4. **Kết quả kỳ vọng:**
   - Lượt đặt giá thấp hơn giá hiện tại bị từ chối rõ ràng.
   - Giá hiện tại cập nhật chính xác thành `150.0`, lịch sử đặt giá tăng dần chặt chẽ.
   - Cả 3 cửa sổ (Seller, Bidder A, Bidder B) nhận sự kiện cập nhật tự động mà không cần khởi động lại ứng dụng.

### Kịch bản 2: Ngắt kết nối đột ngột (Abrupt Client Disconnect)
1. Trong lúc phiên đấu giá đang diễn ra, tắt ngang cửa sổ của **Bidder A** (đóng trực tiếp tiến trình mà không bấm Đăng xuất).
2. **Bidder B** tiếp tục gửi lệnh đặt giá cao hơn (`200.0`) và tải lại danh sách phiên đấu giá.
3. **Kết quả kỳ vọng:**
   - Server dọn dẹp kết nối chết của Bidder A êm ái, không văng ngoại lệ làm sập Server.
   - Bidder B và Seller vẫn hoạt động bình thường, nhận cập nhật giá mới `200.0`.

### Kịch bản 3: Bền vững dữ liệu & Khôi phục sau khi tắt/mở lại Server
1. Sau khi hoàn tất giao dịch đặt giá (và thanh toán `PAID` khi có giao diện), dừng tiến trình **AuctionServer** để kích hoạt Shutdown Hook lưu dữ liệu xuống ổ cứng.
2. Kiểm tra thư mục `auction-server/data/` có đủ file `users.dat`, `auctions.dat` và bản sao lưu `.bak`.
3. Khởi động lại **AuctionServer**, mở lại Client và đăng nhập bằng các tài khoản đã tạo.
4. **Kết quả kỳ vọng:** Toàn bộ tài khoản, phiên đấu giá, giá hiện tại và lịch sử đặt giá được khôi phục nguyên vẹn.

---

## 3. Bảng tổng hợp nghiệm thu cuối Tuần 12

| Hạng mục kiểm thử | Kịch bản kiểm thử tự động / thủ công | Kết quả kỳ vọng | Kết quả thực tế | Người kiểm thử |
| :--- | :--- | :--- | :---: | :--- |
| **CI/CD & Độ phủ** | `mvn clean verify checkstyle:check` | `BUILD SUCCESS`, `0` lỗi Checkstyle, JaCoCo >= 60% | **PASS** *(09/12/2026 — 3/3 module SUCCESS, 0 Checkstyle violations)* | Thành viên 1 |
| **Tích hợp đa Client (Auto)** | `MultiClientIntegrationTest` (5 test case) | Pass toàn bộ test đa Socket, tranh giá, ngắt kết nối, shutdown & phục hồi `.bak` | **PASS** *(09/12/2026 — 5/5 test case xanh)* | Thành viên 1 |
| **Đa Client tranh giá (E2E)** | 1 Server + 3 Client (1 Seller, 2 Bidder) cùng đặt giá | Không mất lượt bid, giá & lịch sử đồng bộ tức thì | *Pending GUI* *(Logic Socket đã PASS ở test tự động)* | Thành viên 1 |
| **Ngắt kết nối đột ngột (E2E)** | Đóng ngang 1 Bidder, Bidder còn lại tiếp tục bid | Dọn socket chết êm ái, không văng ngoại lệ | *Pending GUI* *(Logic Socket đã PASS ở test tự động)* | Thành viên 1 |
| **Bền vững dữ liệu (E2E)** | Thanh toán (`PAID`), tắt hẳn Server rồi khởi động lại | Khôi phục nguyên vẹn tài khoản, phiên, bid và dữ liệu `.bak` | *Pending GUI* *(Shutdown & `.bak` đã PASS ở test tự động)* | Thành viên 1 |