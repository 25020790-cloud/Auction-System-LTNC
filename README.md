# Auction-System-LTNC — Hệ thống Đấu giá Trực tuyến (Client–Server)

Bài tập lớn môn **Lập trình Nâng cao (LTNC 2026)** — Ứng dụng đấu giá trực tuyến đa người dùng xây dựng bằng **Java 17**, **JavaFX 21**, **TCP Socket** và **Maven đa module**.

---

## 1. Giới thiệu hệ thống & Kiến trúc

Hệ thống dùng TCP Socket để nhiều client kết nối tới một máy chủ trung tâm. Bidder và Seller có thể đăng ký/đăng nhập; Seller tạo và quản lý phiên đấu giá; Bidder đặt giá thủ công hoặc đăng ký Auto-Bid. Admin đăng nhập bằng tài khoản có sẵn để xem danh sách người dùng và khóa/mở khóa tài khoản. Server kiểm tra quyền, thời gian và số dư, cập nhật trạng thái, thanh toán người thắng, đẩy thay đổi tới client đang kết nối và lưu dữ liệu xuống file. Client JavaFX có màn hình đăng nhập/đăng ký, danh sách phiên, chi tiết đấu giá, form quản lý phiên cho Seller và màn hình quản lý tài khoản cho Admin.

### Sơ đồ kiến trúc phân tầng (Client–Server & MVC)

```text
+-------------------------------------------------------------------+
|                   AUCTION-CLIENT (JavaFX - MVC)                   |
|  [FXML Views & CSS]  <-->  [Controllers]  <-->  [Client Service]  |
|  - Đăng nhập / Đăng ký     - Quản lý màn hình   - Gửi Request     |
|  - Danh sách phiên         - Platform.runLater  - Nhận Push Event |
|  - Chi tiết / đấu giá      - Seller / Admin account management     |
+---------------------------------+---------------------------------+
                                  |  TCP Socket (Port 8888)
                                  |  ObjectInputStream / ObjectOutputStream
                                  v
+-------------------------------------------------------------------+
|                      AUCTION-SERVER (Java 17)                     |
|  [Network Layer]      AuctionServer  -->  ClientHandler (Thread)  |
|                                               |                   |
|  [Business Layer]     AuctionManager (locks + Scheduler)          |
|                       + AutoBidEngine (PriorityQueue)             |
|                       + Anti-sniping (gia hạn endTime tự động)    |
|                       + Observer (bid/status push events)         |
|                                               |                   |
|  [Persistence Layer]  StorageManager (Binary Serialization)       |
|                       + Atomic Write (.tmp -> .dat)               |
|                       + Auto Backup & Recovery (.bak)             |
|                       + JVM Shutdown Hook (Graceful Shutdown)     |
+-------------------------------------------------------------------+
```

### Cấu trúc dự án đa module

```text
Auction-System-LTNC/
├── pom.xml                           # Cấu hình Maven cha, Checkstyle, JaCoCo, JUnit 5
├── .github/workflows/ci.yml          # GitHub Actions CI/CD tự động build & kiểm thử
├── docs/E2E_TEST_CHECKLIST.md        # Kịch bản kiểm thử thủ công & bảng nghiệm thu E2E
├── auction-server/                   # Module Máy chủ & Logic nghiệp vụ
│   ├── src/main/java/ddc/server/
│   │   ├── dao/                      # StorageManager (lưu/đọc .dat, sao lưu .bak)
│   │   ├── exception/                # Các ngoại lệ nghiệp vụ đấu giá
│   │   ├── factory/                  # Factory khởi tạo thực thể (User/Item)
│   │   ├── manager/                  # AuctionManager, AuctionScheduler, AutoBidEngine
│   │   ├── model/                    # Auction, Bid, AutoBidConfig, User, Item
│   │   ├── network/                  # AuctionServer, ClientHandler, Request, Response
│   │   ├── observer/                 # Giao diện & cơ chế thông báo thời gian thực
│   │   └── util/                     # Tiện ích xác thực & định dạng
│   └── src/test/java/ddc/server/     # Unit Test & MultiClientIntegrationTest
└── auction-client/                   # Module Giao diện người dùng (JavaFX MVC)
    └── src/main/
        ├── java/client/              # HelloApplication, Controller, Service, Admin
        └── resources/client/         # Các tệp giao diện FXML & CSS
```

### Các Design Patterns & Kỹ thuật nâng cao đã áp dụng

| Mẫu thiết kế / Kỹ thuật | Vị trí áp dụng | Vai trò trong hệ thống |
| :--- | :--- | :--- |
| **Client–Server (Multi-threaded TCP)** | `AuctionServer`, `ClientHandler` | Tiếp nhận nhiều Client đồng thời bằng `ExecutorService`, giao tiếp qua `Request`/`Response` tuần tự hóa. |
| **MVC (Model – View – Controller)** | `auction-client` (FXML, Controller, Service) | Tách biệt giao diện hiển thị, luồng xử lý sự kiện người dùng và giao tiếp mạng. |
| **Singleton** | `AuctionManager` | Quản lý tập trung duy nhất danh sách người dùng và phiên đấu giá trên Server. |
| **Factory Method** | `ddc.server.factory` | Đóng gói quá trình khởi tạo các loại đối tượng `User` và `Item` đa hình. |
| **Observer Pattern** | `ddc.server.observer`, `ClientHandler` | Đẩy sự kiện `PUSH_BID_UPDATE`, `PUSH_AUCTION_STATUS` và `PUSH_AUCTION_CLOSED` tới các Client đang kết nối. |
| **DAO / Atomic Persistence** | `StorageManager` | Ghi file nguyên tử qua tệp tạm `.tmp`, sao lưu dự phòng `.bak`, tự phục hồi khi hỏng dữ liệu và lưu êm ái qua Shutdown Hook. |
| **Concurrency Control** | Khóa trong `Auction`/`AuctionManager`, `ScheduledExecutorService` | Đồng bộ lượt đặt giá và thanh toán; kiểm tra trạng thái phiên theo lịch mỗi giây. |
| **Anti-sniping Algorithm** *(Nâng cao)* | `Auction`, `AuctionManager` | Tự động gia hạn thời gian kết thúc phiên (+60 giây) nếu có lượt đặt giá hợp lệ trong 30 giây cuối. |
| **Auto-Bidding Engine** *(Nâng cao)* | `AutoBidConfig`, `AutoBidEngine` | Sử dụng `PriorityQueue` (ưu tiên `maxBid` cao nhất, cùng mức ưu tiên đăng ký sớm hơn) để tự động nâng giá theo bước giá cấu hình. |
| **Socket push** | `Response.Type`, `ClientHandler`, `SocketClient` | Đẩy cập nhật bid, trạng thái `RUNNING` và kết quả đóng/thanh toán tới client đang kết nối. |

### Luồng nghiệp vụ và quy tắc thời gian

- Tài khoản mới đăng ký với vai trò bidder hoặc seller được cấp ví nội bộ **100.000.000 VNĐ**. Tài khoản mẫu cũ có thể có số dư khác mức này.
- Khi seller tạo phiên, server dùng seller đã đăng nhập, kiểm tra giờ bắt đầu chưa qua và giờ kết thúc sau giờ bắt đầu. Server tạo một phiên mới ở trạng thái `OPEN`, giá hiện tại bằng giá khởi điểm và lịch sử bid rỗng; trạng thái/lịch sử do client gửi không được giữ lại.
- `startTime` và `endTime` là Unix epoch milliseconds. Client cần chuyển ngày/giờ người dùng chọn sang milliseconds trước khi tạo đối tượng phiên.
- Bid chỉ được nhận khi phiên `RUNNING` và thời điểm server hiện tại nằm trong khoảng `[startTime, endTime)`. Vì vậy, bid đến sau `endTime` bị từ chối ngay cả khi scheduler chưa kịp cập nhật trạng thái.
- Scheduler kiểm tra phiên mỗi giây. Phiên có bid chuyển qua `FINISHED`, server chuyển tiền từ bidder thắng sang seller rồi lưu trạng thái `PAID`; phiên hết giờ không có bid chuyển sang `CANCELED`.
- Ví là số dư mô phỏng trong ứng dụng, không kết nối cổng thanh toán thật. Dữ liệu được lưu bằng Java serialization trong `data/users.dat` và `data/auctions.dat`, có backup `.bak`; dự án hiện không dùng SQL.

### Chức năng giao diện hiện có

- **Đăng nhập / đăng ký:** hỗ trợ tài khoản Bidder và Seller. Có thể ghi nhớ tên đăng nhập trên máy client; mật khẩu và phiên đăng nhập không được ghi nhớ. Đăng xuất ngắt kết nối và quay lại màn hình đăng nhập.
- **Quản lý người dùng (Admin):** tài khoản `admin` xem danh sách tên đăng nhập, email, vai trò và trạng thái; có thể khóa/mở khóa Bidder hoặc Seller. Server kiểm tra quyền Admin trên từng yêu cầu, từ chối tài khoản bị khóa khi đăng nhập và lưu trạng thái khóa vào `users.dat`. Không thể tự khóa tài khoản Admin đang đăng nhập. Màn hình chỉ nhận dữ liệu hồ sơ an toàn, không nhận mật khẩu/hash.
- **Danh sách phiên:** tìm kiếm, lọc theo danh mục/trạng thái, xem giá và trạng thái hiện tại; ảnh sản phẩm hiển thị nếu Seller đã tải ảnh lên. Seller chỉ thấy nút sửa/xóa trên phiên của mình; thao tác chỉ được phép khi phiên còn `OPEN` và chưa có lượt đặt giá.
- **Chi tiết phiên:** xem thông tin sản phẩm, giá hiện tại, lịch sử đặt giá, người thắng và đếm ngược. Bidder có thể đặt giá thủ công khi phiên `RUNNING`.
- **Auto-Bid:** Bidder có thể nhập giá tối đa và bước tăng trên màn hình chi tiết khi phiên `OPEN` hoặc `RUNNING`. Đăng ký lại sẽ thay cấu hình cũ của bidder trong phiên đó. Cấu hình được lưu cùng phiên; nếu server khởi động lại khi phiên đã `RUNNING`, Auto-Bid tiếp tục xử lý khi có bid mới được chấp nhận. Hiện chưa có nút hủy Auto-Bid.
- **Quản lý phiên của Seller:** form tạo/sửa sản phẩm hỗ trợ các danh mục Electronics, Art, Vehicle; nhập giá khởi điểm và ngày/giờ bắt đầu, kết thúc. Thời gian bắt đầu phải cách hiện tại hơn một phút và thời gian kết thúc phải sau thời gian bắt đầu.
- **Ảnh sản phẩm:** không bắt buộc; chấp nhận PNG, JPG/JPEG, GIF, BMP, tối đa 5 MB. Ảnh được lưu cùng dữ liệu phiên và hiển thị ở danh sách/chi tiết.
- **Chưa triển khai:** biểu đồ đường giá realtime (tính năng tùy chọn trong đề bài). Giao diện cũng chưa có quy trình khôi phục mật khẩu.

---

## 2. Hướng dẫn Cài đặt & Chạy hệ thống

### Yêu cầu môi trường
* **Java Development Kit (JDK):** Phiên bản **17** trở lên (`java -version`).
* **Apache Maven:** Phiên bản **3.8** trở lên (`mvn -version`).
* **Cổng mạng:** Đảm bảo cổng mặc định **`8888`** trên `localhost` đang trống.

### Bước 1: Clone mã nguồn và biên dịch toàn bộ dự án

```bash
git clone https://github.com/25020790-cloud/Auction-System-LTNC.git
cd Auction-System-LTNC
mvn clean install -DskipTests
```

### Bước 2: Chạy máy chủ (`AuctionServer`)

* **Cách 1 — Chạy bằng dòng lệnh Maven:**
  ```bash
  mvn -pl auction-server exec:java -Dexec.mainClass="ddc.server.network.AuctionServer"
  ```
* **Cách 2 — Chạy trực tiếp trên IDE (IntelliJ IDEA / VS Code):**
  Mở tệp `auction-server/src/main/java/ddc/server/network/AuctionServer.java` và chạy phương thức `main`.

> Khi thành công, màn hình console sẽ hiển thị: `Auction server is listening on port 8888`. Dữ liệu mẫu mặc định sẽ được tự động khởi tạo trong thư mục `auction-server/data/` nếu chưa tồn tại.

### Bước 3: Chạy ứng dụng khách (`ClientApp`)

Mở một hoặc nhiều cửa sổ Terminal mới (có thể mở **3 cửa sổ** cho 1 Seller và 2 Bidder để demo đa Client) và chạy:

```bash
mvn -pl auction-client javafx:run
```

*(Hoặc chạy trực tiếp lớp khởi chạy JavaFX `client.HelloApplication` trong module `auction-client` từ IDE.)*

### Bước 4: Chạy kiểm thử tự động, Checkstyle & đo độ phủ JaCoCo

```bash
mvn clean verify checkstyle:check
```

* **Báo cáo độ phủ JaCoCo** được sinh tự động tại: `auction-server/target/site/jacoco/index.html`.
* Maven verify chạy unit/integration tests, kiểm tra Checkstyle và ngưỡng coverage JaCoCo được cấu hình trong `pom.xml`.

---

## 3. Danh sách Tài khoản & Dữ liệu mẫu (Kiểm thử nhanh)

Khi khởi chạy `AuctionServer` lần đầu, `StorageManager` tự động tạo sẵn bộ tài khoản và phiên đấu giá mẫu sau để giảng viên kiểm thử ngay mà không cần đăng ký thủ công:

### Tài khoản mẫu

| Vai trò | Tên đăng nhập (`username`) | Mật khẩu (`password`) | Email | Số dư / Quyền hạn |
| :--- | :--- | :--- | :--- | :--- |
| **Admin** | `admin` | `admin123` | `admin@ddc.vn` | `SUPER_ADMIN` |
| **Seller** | `seller1` | `123456` | `seller1@ddc.vn` | `100,000,000 VNĐ` khi tạo dữ liệu mẫu mới |
| **Bidder 1** | `bidder1` | `123456` | `bidder1@ddc.vn` | `50,000,000 VNĐ` trong dữ liệu mẫu mới |
| **Bidder 2** | `bidder2` | `123456` | `bidder2@ddc.vn` | `80,000,000 VNĐ` trong dữ liệu mẫu mới |

Tài khoản mẫu chỉ được tạo khi các file dữ liệu chưa tồn tại. Nếu đã có `users.dat`/`auctions.dat`, số dư và trạng thái được giữ theo dữ liệu đã lưu.

### Phiên đấu giá mẫu khởi tạo sẵn (trạng thái `RUNNING`)

| Mã phiên | Sản phẩm | Danh mục | Giá khởi điểm | Thời lượng mặc định |
| :--- | :--- | :--- | ---: | :--- |
| `AUC-01` | MacBook Pro M3 (16GB RAM, 512GB SSD) | `Electronics` | `25,000,000 VNĐ` | 24 giờ |
| `AUC-02` | Tranh Sơn Dầu Phố Cổ (Bùi Xuân Phái) | `Art` | `10,000,000 VNĐ` | 48 giờ |
| `AUC-03` | Vespa Sprint 150 (Piaggio 2024) | `Vehicle` | `45,000,000 VNĐ` | 72 giờ |

---

## 4. Kịch bản Demo trực tiếp (1 Server + 3 Client)

1. Khởi chạy một `AuctionServer`, sau đó đăng nhập các client bằng `admin`, `seller1`, `bidder1` và `bidder2`.
2. Cho bidder đặt các mức giá tăng dần trên một phiên `RUNNING`; các client nhận push giá. Server từ chối giá không cao hơn giá hiện tại, vượt số dư khả dụng hoặc gửi sau giờ kết thúc.
3. Để kiểm tra Anti-sniping, đặt giá hợp lệ trong 30 giây cuối; server gia hạn thời gian phiên thêm 60 giây và phát push phiên đã cập nhật.
4. Đăng nhập `seller1`, tạo một phiên với thời gian bắt đầu cách hiện tại hơn một phút; kiểm tra sản phẩm xuất hiện trong danh sách. Thử sửa/xóa khi phiên còn `OPEN` và chưa có bid. Có thể chọn ảnh sản phẩm trong form.
5. Đăng nhập bidder trên client khác, mở chi tiết phiên khi `RUNNING`, thử đặt giá thủ công và đăng ký Auto-Bid. Kiểm tra các client nhận push giá/trạng thái và số dư cập nhật sau khi phiên kết thúc.
6. Dừng `AuctionServer` để kích hoạt Shutdown Hook rồi khởi động lại; xác nhận dữ liệu đã lưu trong `.dat` được nạp lại. Phiên vẫn chạy theo mốc thời gian đã lưu, không được đặt lại về thời điểm hiện tại.
7. Đăng nhập `admin` (`admin123`), khóa một tài khoản kiểm thử và xác nhận tài khoản đó không thể đăng nhập; mở khóa lại rồi khởi động lại server để xác nhận trạng thái được lưu. Admin có thể làm mới danh sách để xem trạng thái hiện tại.

---

## 5. Bảng phân công & Đóng góp của 5 thành viên

| STT | Thành viên | Vai trò | Nhiệm vụ & Đóng góp chính |
| :---: | :--- | :--- | :--- |
| 1 | **Dương Danh Phát** | **Backend 1** *(CI/CD, Kiểm thử & Tài liệu)* | Cấu hình Maven đa module, Checkstyle (`google_checks.xml`), JaCoCo ($\ge 60\%$) và GitHub Actions CI/CD; viết bộ kiểm thử tích hợp đa Client (`MultiClientIntegrationTest`), tài liệu kiểm thử `docs/E2E_TEST_CHECKLIST.md`, hoàn thiện `README.md` và tổng kiểm thử trước bảo vệ. |
| 2 | **Nguyễn Duy Thành** | **Backend 2** *(Nghiệp vụ lõi & Anti-sniping)* | Xây dựng mô hình nghiệp vụ `Auction`, `AuctionManager`, `AuctionScheduler`, đồng bộ hóa đa luồng bằng `ReentrantLock`, xử lý vòng đời phiên đấu giá và triển khai tính năng nâng cao **Anti-sniping Algorithm**. |
| 3 | **Tân Nguyễn** | **Backend 3** *(Mạng Socket & Auto-Bidding)* | Thiết kế kiến trúc mạng TCP (`AuctionServer`, `ClientHandler`, giao thức `Request`/`Response`), cơ chế `AuctionObserver` broadcast thời gian thực, xử lý sự cố mạng và triển khai tính năng nâng cao **Auto-Bidding (`AutoBidEngine`)**. |
| 4 | **Đan Dương** | **Database / Persistence** | Thiết kế `StorageManager` lưu trữ nhị phân bằng Atomic Write (`.tmp` $\to$ `.dat`), dữ liệu mẫu mặc định, sao lưu/phục hồi tự động từ `.bak`, Shutdown Hook và đảm bảo tương thích `Serializable` cho các mô hình mới. |
| 5 | **Trần Khánh Văn** | **Frontend** *(JavaFX MVC)* | Xây dựng các màn hình JavaFX (`FXML`, `Controller`, `Client Service`) cho đăng nhập/đăng ký, danh sách và chi tiết phiên; tích hợp đặt giá, Auto-Bid, đăng xuất, quản lý phiên của Seller và tải ảnh sản phẩm. |

## 6. Báo cáo dự án

[Xem báo cáo dự án trên Google Drive](https://drive.google.com/file/d/1kcWwXk75CZXzx3jVGHz76gwDB7mDUnHc/view?usp=sharing)
