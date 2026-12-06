# End-to-End (E2E) Test Checklist — AuctionProject (Tuần 11–12)

Tài liệu này mô tả bộ kịch bản kiểm thử thủ công đầu–cuối (GUI ↔ Network ↔ Logic ↔ Data) cho hệ thống đấu giá `AuctionProject`, nhằm nghiệm thu khả năng hoạt động đồng thời nhiều Client, xử lý lỗi mạng, vòng đời trạng thái phiên đấu giá và tính bền vững dữ liệu khi tắt/bật lại Server.

---

## 1. Môi trường & Chuẩn bị trước khi kiểm thử

- **Phiên bản JDK:** JDK 17+
- **Lệnh kiểm tra tự động trước khi chạy thủ công:** `mvn clean verify checkstyle:check`
- **Thứ tự khởi động:**
  1. Khởi chạy `AuctionServer` (`ddc.server.network.AuctionServer`) — mặc định lắng nghe cổng `8888`.
  2. Khởi chạy đồng thời 3 tiến trình Client (`auction-client`):
     - **Client 1 (Seller):** tài khoản `seller_e2e`
     - **Client 2 (Bidder A):** tài khoản `bidder_a`
     - **Client 3 (Bidder B):** tài khoản `bidder_b`
- **Lưu ý dữ liệu sạch:** Trước khi chạy vòng test mới, sao lưu hoặc xóa thư mục `auction-server/data/` (nếu cần test từ trạng thái trắng).

---

## 2. Chi tiết kịch bản kiểm thử thủ công

### Kịch bản 1: Đăng ký, Đăng nhập & Tạo phiên đấu giá
| Bước | Thao tác thực hiện | Kết quả kỳ vọng | Trạng thái |
| :--- | :--- | :--- | :---: |
| 1.1 | Trên Client 1, đăng ký tài khoản vai trò `SELLER` (`seller_e2e`) và đăng nhập. | Đăng ký thành công; đăng nhập vào màn hình chính hiển thị đúng vai trò Seller. | [ ] Pending |
| 1.2 | Trên Client 2 và Client 3, đăng ký 2 tài khoản vai trò `BIDDER` (`bidder_a`, `bidder_b`) và đăng nhập. | Cả hai đăng ký và đăng nhập thành công, thấy danh sách phiên đấu giá hiện có. | [ ] Pending |
| 1.3 | Client 1 tạo một phiên đấu giá mới (giá khởi điểm `100.0`, thời lượng 2 phút, trạng thái `RUNNING`). | Phiên mới xuất hiện trong danh sách của cả 3 Client với đúng thông tin sản phẩm và giá khởi điểm `100.0`. | [ ] Pending |
| 1.4 | Client 1 (Seller) thử đặt giá vào chính sản phẩm mình tạo. | Hệ thống từ chối đặt giá (chặn Seller tự bid sản phẩm của mình) và giữ nguyên giá hiện tại. | [ ] Pending |

### Kịch bản 2: Đa Client tranh giá đồng thời (Concurrent Bidding)
| Bước | Thao tác thực hiện | Kết quả kỳ vọng | Trạng thái |
| :--- | :--- | :--- | :---: |
| 2.1 | Client 2 (`bidder_a`) và Client 3 (`bidder_b`) cùng mở phòng đấu giá của phiên vừa tạo. | Cả hai hiển thị giá hiện tại `100.0` và đồng hồ đếm ngược đồng bộ. | [ ] Pending |
| 2.2 | Client 2 đặt giá `100.0` (bằng giá hiện tại) và `90.0` (thấp hơn giá hiện tại). | Hệ thống từ chối cả hai lượt bid, thông báo giá không hợp lệ; lịch sử bid không thay đổi. | [ ] Pending |
| 2.3 | Client 2 và Client 3 liên tục đặt giá tranh nhau (`120.0`, `150.0`, `180.0`, `200.0`, `250.0`) trong thời gian ngắn. | Không mất lượt đặt giá hợp lệ; giá cao nhất (`250.0`) và lịch sử đặt giá cập nhật tức thì trên cả 3 màn hình (Seller + 2 Bidder) mà không cần tải lại thủ công. | [ ] Pending |

### Kịch bản 3: Ngắt kết nối đột ngột (Network Edge Cases)
| Bước | Thao tác thực hiện | Kết quả kỳ vọng | Trạng thái |
| :--- | :--- | :--- | :---: |
| 3.1 | Khi phiên đang `RUNNING`, đóng ngang cửa sổ ứng dụng của Client 2 (`bidder_a`) mà không bấm đăng xuất. | Server bắt ngoại lệ `EOFException`/`SocketException`, gỡ `ClientHandler` khỏi `activeClients` và hủy `AuctionObserver` êm ái, không làm sập Server. | [ ] Pending |
| 3.2 | Client 3 (`bidder_b`) tiếp tục đặt mức giá mới (`300.0`) ngay sau khi Client 2 thoát ngang. | Lượt đặt giá `300.0` thành công; Client 1 (Seller) vẫn nhận thông báo cập nhật giá tức thì; Server không văng lỗi khi broadcast. | [ ] Pending |
| 3.3 | Tắt ngang tiến trình `AuctionServer` trong khi Client 3 vẫn đang mở giao diện. | Client 3 không bị treo ứng dụng; hiển thị hộp thoại cảnh báo mất kết nối (`AlertType.ERROR`). | [ ] Pending |

### Kịch bản 4: Tự động hết giờ & Vòng đời trạng thái cuối phiên (`FINISHED` / `PAID` / `CANCELED`)
| Bước | Thao tác thực hiện | Kết quả kỳ vọng | Trạng thái |
| :--- | :--- | :--- | :---: |
| 4.1 | Chờ phiên có người đặt giá (giá cao nhất `300.0` thuộc `bidder_b`) hết thời gian (`endTime`). | `AuctionScheduler` tự động chuyển trạng thái sang `FINISHED`, gửi `PUSH_AUCTION_CLOSED`; giao diện tự động khóa ô nhập giá và nút đặt giá. | [ ] Pending |
| 4.2 | Kiểm tra nút thao tác trên màn hình người thắng (`bidder_b`) và người bán (`seller_e2e`). | `bidder_b` thấy nút **Thanh toán (`PAID`)**; `seller_e2e` / `Admin` thấy nút **Hủy phiên (`CANCELED`)**. | [ ] Pending |
| 4.3 | `bidder_b` bấm **Thanh toán** để xác nhận thanh toán cho phiên đã thắng. | Trạng thái phiên chuyển từ `FINISHED` sang `PAID` và đồng bộ trên màn hình các Client liên quan. | [ ] Pending |
| 4.4 | Tạo thêm 1 phiên mới có thời lượng ngắn (30 giây), **không** ai đặt giá và chờ hết giờ. | Khi hết giờ với `bids.isEmpty()`, `AuctionScheduler` tự động chuyển phiên sang `CANCELED` và thông báo cập nhật tới các Client. | [ ] Pending |

### Kịch bản 5: Bền vững dữ liệu & Khôi phục sau khi tắt/bật Server (Persistence & Backup)
| Bước | Thao tác thực hiện | Kết quả kỳ vọng | Trạng thái |
| :--- | :--- | :--- | :---: |
| 5.1 | Sau khi hoàn tất Kịch bản 4 (đã có phiên `PAID` và phiên `CANCELED`), dừng tiến trình `AuctionServer` và kiểm tra thư mục dữ liệu. | ShutdownHook lưu toàn bộ dữ liệu xuống `users.dat`, `auctions.dat` cùng các bản sao lưu dự phòng `.bak`. | [ ] Pending |
| 5.2 | Khởi động lại `AuctionServer`, mở Client đăng nhập lại bằng `seller_e2e` và `bidder_b`. | Toàn bộ tài khoản, danh sách phiên đấu giá, lịch sử đặt giá, giá cuối cùng (`300.0`) và trạng thái `PAID`/`CANCELED` được khôi phục nguyên vẹn. | [ ] Pending |
| 5.3 | (Kiểm tra phục hồi `.bak`) Tắt Server, làm hỏng nội dung file `auctions.dat` (giữ nguyên `auctions.dat.bak`), rồi bật lại Server. | `StorageManager` bắt lỗi đọc (`StreamCorruptedException`) và tự động khôi phục dữ liệu từ `auctions.dat.bak` thành công. | [ ] Pending |

---

## 3. Bảng tổng hợp nghiệm thu cuối Tuần 12

| Hạng mục kiểm thử | Kịch bản kiểm thử tự động / thủ công | Kết quả kỳ vọng | Kết quả thực tế | Người kiểm thử |
| :--- | :--- | :--- | :---: | :--- |
| **CI/CD & Độ phủ** | `mvn clean verify checkstyle:check` | `BUILD SUCCESS`, `0` lỗi Checkstyle, JaCoCo $\ge 60\%$ | _Pending_ | Thành viên 1 |
| **Tích hợp đa Client (Auto)** | `MultiClientIntegrationTest` | Pass toàn bộ test đa Socket, tranh giá, ngắt kết nối | _Pending_ | Thành viên 1 |
| **Đa Client tranh giá (E2E)** | 1 Server + 3 Client (1 Seller, 2 Bidder) cùng đặt giá | Không mất lượt bid, giá & lịch sử đồng bộ tức thì | _Pending_ | Thành viên 1 |
| **Ngắt kết nối đột ngột (E2E)** | Đóng ngang 1 Bidder, Bidder còn lại tiếp tục bid | Dọn socket chết êm ái, không văng ngoại lệ | _Pending_ | Thành viên 1 |
| **Bền vững dữ liệu (E2E)** | Thanh toán (`PAID`), tắt hẳn Server rồi khởi động lại | Khôi phục nguyên vẹn tài khoản, phiên, bid và `PAID` | _Pending_ | Thành viên 1 |